package com.example.ads;

import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.Record;
import org.neo4j.driver.Result;
import org.neo4j.driver.Session;
import org.neo4j.driver.SessionConfig;
import org.neo4j.driver.summary.SummaryCounters;
import org.neo4j.driver.types.Node;
import org.neo4j.driver.types.Path;
import org.neo4j.driver.types.Relationship;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Acesso ao Neo4j. Todas as consultas usam parâmetros ($nome), nunca concatenação de texto.
 * A lógica de negócio (regras, sugestão de salas, pedidos) está em Cypher; o Java só a invoca.
 */
public class Neo4jService implements AutoCloseable {

    private Driver driver;
    private String database = "neo4j";

    // ------------------------------------------------------------------ ligação

    public void connect(String uri, String user, String password, String database) {
        close();
        Driver candidate = GraphDatabase.driver(uri, AuthTokens.basic(user, password));
        try {
            candidate.verifyConnectivity();
        } catch (RuntimeException ex) {
            candidate.close();
            throw ex;
        }
        this.driver = candidate;
        this.database = database.isBlank() ? "neo4j" : database;
    }

    @Override
    public void close() {
        if (driver != null) {
            driver.close();
            driver = null;
        }
    }

    public List<Map<String, Object>> query(String cypher, Map<String, Object> params) {
        if (driver == null) {
            throw new IllegalStateException("Sem ligação à base de dados.");
        }
        try (Session session = driver.session(SessionConfig.forDatabase(database))) {
            Result result = session.run(cypher, params);
            List<Map<String, Object>> rows = new ArrayList<>();
            while (result.hasNext()) {
                Record record = result.next();
                Map<String, Object> row = new LinkedHashMap<>();
                for (String key : record.keys()) {
                    row.put(key, record.get(key).asObject());
                }
                rows.add(row);
            }
            return rows;
        }
    }

    private List<Map<String, Object>> query(String cypher) {
        return query(cypher, Map.of());
    }

    // ------------------------------------------------------------------ consola (Cypher livre)

    /** Resultado de uma instrução executada na consola: linhas (limitadas) e resumo das alterações. */
    public record ExecResult(List<Map<String, Object>> rows, boolean truncated, String counters, GraphData graph) {}

    /** Nó, relação e conjunto de grafo extraídos do resultado de uma consulta (para o separador Grafo). */
    public record GNode(String id, List<String> labels, String caption, String props) {}

    public record GEdge(String from, String to, String type) {}

    public record GraphData(List<GNode> nodes, List<GEdge> edges) {
        public boolean isEmpty() {
            return nodes.isEmpty();
        }
    }

    private static final int MAX_GRAPH_NODES = 300;

    /**
     * Executa uma única instrução Cypher escrita/editada pelo utilizador. Devolve no máximo maxRows linhas
     * e um resumo (nós/relações criados ou apagados, propriedades alteradas).
     */
    public ExecResult execute(String cypher, int maxRows) {
        if (driver == null) {
            throw new IllegalStateException("Sem ligação à base de dados.");
        }
        try (Session session = driver.session(SessionConfig.forDatabase(database))) {
            Result result = session.run(cypher);
            List<Map<String, Object>> rows = new ArrayList<>();
            boolean truncated = false;
            Map<String, GNode> gNodes = new LinkedHashMap<>();
            Map<String, GEdge> gEdges = new LinkedHashMap<>();
            while (result.hasNext()) {
                Record record = result.next();
                if (rows.size() >= maxRows) {
                    truncated = true;
                    continue; // consome o resto para que a escrita termine e o resumo fique completo
                }
                Map<String, Object> row = new LinkedHashMap<>();
                for (String key : record.keys()) {
                    Object value = record.get(key).asObject();
                    row.put(key, value);
                    collectGraph(value, gNodes, gEdges);
                }
                rows.add(row);
            }
            SummaryCounters c = result.consume().counters();
            return new ExecResult(rows, truncated, describe(c),
                    new GraphData(new ArrayList<>(gNodes.values()), new ArrayList<>(gEdges.values())));
        }
    }

    /** Recolhe nós, relações e caminhos de um valor devolvido pela consulta (incluindo listas e mapas). */
    private static void collectGraph(Object value, Map<String, GNode> nodes, Map<String, GEdge> edges) {
        if (value instanceof Node n) {
            putNode(n, nodes);
        } else if (value instanceof Relationship r) {
            putEdge(r, nodes, edges);
        } else if (value instanceof Path p) {
            for (Node n : p.nodes()) {
                putNode(n, nodes);
            }
            for (Relationship r : p.relationships()) {
                putEdge(r, nodes, edges);
            }
        } else if (value instanceof List<?> list) {
            for (Object o : list) {
                collectGraph(o, nodes, edges);
            }
        } else if (value instanceof Map<?, ?> map) {
            for (Object o : map.values()) {
                collectGraph(o, nodes, edges);
            }
        }
    }

    private static void putNode(Node n, Map<String, GNode> nodes) {
        GNode existing = nodes.get(n.elementId());
        if ((existing == null && nodes.size() >= MAX_GRAPH_NODES)) {
            return;
        }
        List<String> labels = new ArrayList<>();
        n.labels().forEach(labels::add);
        Map<String, Object> props = n.asMap();
        String caption = null;
        for (String key : new String[] {"name", "id", "code", "description", "detail", "title"}) {
            if (props.get(key) != null) {
                caption = String.valueOf(props.get(key));
                break;
            }
        }
        if (caption == null) {
            caption = props.isEmpty() ? (labels.isEmpty() ? "?" : labels.get(0)) : String.valueOf(props.values().iterator().next());
        }
        String text = props.entrySet().stream().map(e -> e.getKey() + ": " + e.getValue()).collect(Collectors.joining("\n"));
        nodes.put(n.elementId(), new GNode(n.elementId(), labels, caption, text));
    }

    private static void putEdge(Relationship r, Map<String, GNode> nodes, Map<String, GEdge> edges) {
        String from = r.startNodeElementId();
        String to = r.endNodeElementId();
        if (nodes.size() < MAX_GRAPH_NODES) {
            nodes.putIfAbsent(from, new GNode(from, List.of(), "?", ""));
            nodes.putIfAbsent(to, new GNode(to, List.of(), "?", ""));
        }
        if (nodes.containsKey(from) && nodes.containsKey(to)) {
            edges.put(r.elementId(), new GEdge(from, to, r.type()));
        }
    }

    private static String describe(SummaryCounters c) {
        if (!c.containsUpdates()) {
            return "sem alterações";
        }
        List<String> parts = new ArrayList<>();
        if (c.nodesCreated() > 0) parts.add(c.nodesCreated() + " nós criados");
        if (c.nodesDeleted() > 0) parts.add(c.nodesDeleted() + " nós apagados");
        if (c.relationshipsCreated() > 0) parts.add(c.relationshipsCreated() + " relações criadas");
        if (c.relationshipsDeleted() > 0) parts.add(c.relationshipsDeleted() + " relações apagadas");
        if (c.propertiesSet() > 0) parts.add(c.propertiesSet() + " propriedades definidas");
        if (c.labelsAdded() > 0) parts.add(c.labelsAdded() + " etiquetas adicionadas");
        if (c.indexesAdded() > 0 || c.constraintsAdded() > 0) parts.add("esquema alterado");
        return parts.isEmpty() ? "alterações aplicadas" : String.join(", ", parts);
    }

    // ------------------------------------------------------------------ geral

    public List<Map<String, Object>> summary() {
        return query("""
                RETURN COUNT { (:Lesson) } AS lessons, COUNT { (:Room) } AS rooms,
                       COUNT { (:Violation) } AS violations, COUNT { (:RoomChangeRequest) } AS requests
                """);
    }

    public List<Map<String, Object>> versions() {
        return query("""
                MATCH (v:TimetableVersion)
                RETURN v.id AS id, v.author AS author, toString(v.date) AS date, v.description AS description
                ORDER BY id
                """);
    }

    // ------------------------------------------------------------------ item 2: violações e regras

    public List<Map<String, Object>> violationsPerRule(String version) {
        return query("""
                MATCH (r:Rule)
                OPTIONAL MATCH (x:Violation)-[:VIOLATES_RULE]->(r), (x)-[:IN_VERSION]->(:TimetableVersion {id: $version})
                RETURN r.id AS rule, r.description AS description, r.active AS active, count(x) AS violations
                ORDER BY rule
                """, Map.of("version", version));
    }

    public List<Map<String, Object>> violationDetails(String version, String rule, int limit) {
        return query("""
                MATCH (x:Violation)-[:VIOLATES_RULE]->(:Rule {id: $rule}),
                      (x)-[:IN_VERSION]->(:TimetableVersion {id: $version})
                OPTIONAL MATCH (x)-[:AFFECTS_LESSON]->(l:Lesson)
                WITH x, collect(l.id) AS lessons
                RETURN x.id AS violation, x.detail AS detail, lessons[0..4] AS lessons
                ORDER BY violation
                LIMIT $limit
                """, Map.of("version", version, "rule", rule, "limit", limit));
    }

    public List<Map<String, Object>> rules() {
        return query("""
                MATCH (r:Rule)
                RETURN r.id AS id, r.description AS description, r.active AS active,
                       r.maxHours AS maxHours, r.earliestStartMin AS earliestStartMin, r.latestEndMin AS latestEndMin
                ORDER BY id
                """);
    }

    /** As regras são dados: alterar um parâmetro altera a verificação sem mexer no código. */
    public void updateRule(String id, boolean active, Integer maxHours, Integer earliestStartMin, Integer latestEndMin) {
        StringBuilder cypher = new StringBuilder("MATCH (r:Rule {id: $id}) SET r.active = $active");
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("active", active);
        if (maxHours != null) {
            cypher.append(", r.maxHours = $maxHours");
            params.put("maxHours", maxHours);
        }
        if (earliestStartMin != null) {
            cypher.append(", r.earliestStartMin = $earliestStartMin");
            params.put("earliestStartMin", earliestStartMin);
        }
        if (latestEndMin != null) {
            cypher.append(", r.latestEndMin = $latestEndMin");
            params.put("latestEndMin", latestEndMin);
        }
        cypher.append(" RETURN r.id AS id");
        query(cypher.toString(), params);
    }

    // ------------------------------------------------------------------ item 4: atribuição de salas

    public List<Map<String, Object>> lessonsWithoutRoom(int limit) {
        return query("""
                MATCH (l:Lesson)-[:REQUIRES_FEATURE]->(f:RoomFeature)
                WHERE NOT (l)-[:OCCURS_IN_ROOM]->(:Room)
                RETURN l.id AS lesson, f.name AS requestedFeature, toString(l.date) AS date, l.startTime AS start
                ORDER BY lesson
                LIMIT $limit
                """, Map.of("limit", limit));
    }

    public List<Map<String, Object>> lessonInfo(String lessonId) {
        return query("""
                MATCH (sh:Shift)-[:HAS_LESSON]->(l:Lesson {id: $lessonId})
                OPTIONAL MATCH (uc:CurricularUnit)-[:HAS_SHIFT]->(sh)
                OPTIONAL MATCH (l)-[:OCCURS_IN_ROOM]->(r:Room)
                OPTIONAL MATCH (l)-[:REQUIRES_FEATURE]->(f:RoomFeature)
                RETURN uc.name AS uc, sh.code AS shift, sh.enrolled AS enrolled, toString(l.date) AS date,
                       l.startTime AS start, l.endTime AS end, r.name AS room, r.capacityNormal AS capacity,
                       f.name AS requestedFeature
                LIMIT 1
                """, Map.of("lessonId", lessonId));
    }

    /** Cinco melhores salas: capacidade suficiente, característica pedida, livres no horário; menos lugares livres primeiro. */
    public List<Map<String, Object>> suggestRooms(String lessonId) {
        return query("""
                MATCH (l:Lesson {id: $lessonId})<-[:HAS_LESSON]-(sh:Shift),
                      (l)-[:BELONGS_TO_VERSION]->(ver:TimetableVersion)
                OPTIONAL MATCH (l)-[:REQUIRES_FEATURE]->(f:RoomFeature)
                WITH l, sh, ver, f
                MATCH (r:Room)
                WHERE r.capacityNormal >= sh.enrolled
                  AND (f IS NULL OR (r)-[:HAS_FEATURE]->(f))
                  AND NOT EXISTS {
                    MATCH (o:Lesson)-[:OCCURS_IN_ROOM]->(r), (o)-[:BELONGS_TO_VERSION]->(ver)
                    WHERE o.id <> l.id AND o.date = l.date
                      AND o.startMin < l.endMin AND l.startMin < o.endMin
                  }
                RETURN r.name AS room, r.capacityNormal AS capacity, sh.enrolled AS enrolled,
                       r.capacityNormal - sh.enrolled AS spareSeats
                ORDER BY spareSeats ASC
                LIMIT 5
                """, Map.of("lessonId", lessonId));
    }

    public List<String> roomNames() {
        List<String> names = new ArrayList<>();
        for (Map<String, Object> row : query("MATCH (r:Room) RETURN r.name AS name ORDER BY name")) {
            names.add(String.valueOf(row.get("name")));
        }
        return names;
    }

    // ------------------------------------------------------------------ item 7: pedidos de mudança de sala

    public List<Map<String, Object>> requests() {
        return query("""
                MATCH (q:RoomChangeRequest)-[:CONCERNS_LESSON]->(l:Lesson)
                OPTIONAL MATCH (q)-[:PROPOSES_ROOM]->(r:Room)
                OPTIONAL MATCH (l)-[:OCCURS_IN_ROOM]->(cur:Room)
                RETURN q.id AS request, q.status AS status, q.reason AS reason, l.id AS lesson,
                       cur.name AS currentRoom, r.name AS proposedRoom, q.previousRoom AS previousRoom,
                       toString(q.createdAt) AS createdAt
                ORDER BY q.createdAt DESC
                """);
    }

    public String createRequest(String lessonId, String room, String reason) {
        String id = "REQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        List<Map<String, Object>> rows = query("""
                MATCH (l:Lesson {id: $lessonId}), (r:Room {name: $room})
                CREATE (q:RoomChangeRequest {id: $id, reason: $reason, status: 'OPEN', createdAt: datetime()})
                CREATE (q)-[:CONCERNS_LESSON]->(l)
                CREATE (q)-[:PROPOSES_ROOM]->(r)
                RETURN q.id AS id
                """, Map.of("lessonId", lessonId, "room", room, "reason", reason, "id", id));
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("A aula \"" + lessonId + "\" ou a sala \"" + room + "\" não existe.");
        }
        return id;
    }

    /**
     * Verificação ANTES de aprovar um pedido: lotação da sala proposta, aulas em conflito nessa sala e data,
     * e se a sala tem a característica pedida (esta última só é um aviso, por haver vocabulários diferentes).
     */
    public List<Map<String, Object>> previewApproval(String requestId) {
        return query("""
                MATCH (q:RoomChangeRequest {id: $id})-[:CONCERNS_LESSON]->(l:Lesson), (q)-[:PROPOSES_ROOM]->(r:Room)
                MATCH (sh:Shift)-[:HAS_LESSON]->(l)
                OPTIONAL MATCH (l)-[:REQUIRES_FEATURE]->(f:RoomFeature)
                OPTIONAL MATCH (o:Lesson)-[:OCCURS_IN_ROOM]->(r)
                WHERE o.id <> l.id AND o.date = l.date AND o.startMin < l.endMin AND l.startMin < o.endMin
                WITH l, r, sh, f, count(DISTINCT o) AS clashes
                RETURN l.id AS lesson, r.name AS room, sh.enrolled AS enrolled, r.capacityNormal AS capacity,
                       (r.capacityNormal IS NOT NULL AND r.capacityNormal >= sh.enrolled) AS capacityOk,
                       (f IS NULL OR EXISTS { (r)-[:HAS_FEATURE]->(f) }) AS featureOk,
                       f.name AS requestedFeature, clashes AS clashingLessons
                """, Map.of("id", requestId));
    }

    /** Aprova o pedido: a aula passa para a sala proposta e a sala anterior fica guardada no pedido. */
    public List<Map<String, Object>> approveRequest(String id) {
        return query("""
                MATCH (q:RoomChangeRequest {id: $id, status: 'OPEN'})-[:CONCERNS_LESSON]->(l:Lesson),
                      (q)-[:PROPOSES_ROOM]->(newRoom:Room)
                OPTIONAL MATCH (l)-[old:OCCURS_IN_ROOM]->(oldRoom:Room)
                SET q.status = 'APPROVED', q.previousRoom = oldRoom.name, q.resolvedAt = datetime()
                DELETE old
                CREATE (l)-[:OCCURS_IN_ROOM]->(newRoom)
                RETURN q.id AS request, l.id AS lesson, q.previousRoom AS fromRoom, newRoom.name AS toRoom
                """, Map.of("id", id));
    }

    public int rejectRequest(String id) {
        return query("""
                MATCH (q:RoomChangeRequest {id: $id, status: 'OPEN'})
                SET q.status = 'REJECTED', q.resolvedAt = datetime()
                RETURN q.id AS request
                """, Map.of("id", id)).size();
    }

    /** Verificação em tempo real de uma aula depois de uma mudança: capacidade e conflitos de sala. */
    public List<Map<String, Object>> checkLesson(String lessonId) {
        return query("""
                MATCH (sh:Shift)-[:HAS_LESSON]->(l:Lesson {id: $lessonId})-[:OCCURS_IN_ROOM]->(r:Room)
                OPTIONAL MATCH (o:Lesson)-[:OCCURS_IN_ROOM]->(r)
                WHERE o.id <> l.id AND o.date = l.date AND o.startMin < l.endMin AND l.startMin < o.endMin
                RETURN l.id AS lesson, r.name AS room, r.capacityNormal >= sh.enrolled AS capacityOk,
                       count(o) AS clashingLessons
                """, Map.of("lessonId", lessonId));
    }

    // ------------------------------------------------------------------ métricas e versões

    public List<Map<String, Object>> violationsByVersion() {
        return query("""
                MATCH (x:Violation)-[:IN_VERSION]->(v:TimetableVersion), (x)-[:VIOLATES_RULE]->(r:Rule)
                RETURN v.id AS version, r.id AS rule, r.description AS description, count(x) AS violations
                ORDER BY version, rule
                """);
    }

    public List<Map<String, Object>> freeSeatsPerRoom(int limit) {
        return query("""
                MATCH (sh:Shift)-[:HAS_LESSON]->(l:Lesson)-[:OCCURS_IN_ROOM]->(r:Room)
                WHERE r.capacityNormal IS NOT NULL
                RETURN r.name AS room, count(l) AS lessons, round(avg(r.capacityNormal - sh.enrolled), 1) AS avgFreeSeats
                ORDER BY lessons DESC
                LIMIT $limit
                """, Map.of("limit", limit));
    }
}