package com.example.ads;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Consultas Cypher pré-definidas da consola, organizadas por grupo. Os marcadores {{version}}, {{rule}},
 * {{lesson}} e {{room}} são substituídos pelos valores dos campos da consola; depois de carregado, o
 * texto pode ser editado livremente antes de ser enviado ao Neo4j.
 */
public final class QueryTemplates {
    private QueryTemplates() {}

    public record Template(String title, String cypher) {}

    public static Map<String, List<Template>> groups() {
        Map<String, List<Template>> g = new LinkedHashMap<>();

        g.put("Violações e regras", List.of(
            new Template("Violações por regra (versão)", """
                MATCH (r:Rule)
                OPTIONAL MATCH (x:Violation)-[:VIOLATES_RULE]->(r), (x)-[:IN_VERSION]->(:TimetableVersion {id: '{{version}}'})
                RETURN r.id AS rule, r.description AS description, r.active AS active, count(x) AS violations
                ORDER BY rule"""),
            new Template("Detalhe das violações de uma regra", """
                MATCH (x:Violation)-[:VIOLATES_RULE]->(:Rule {id: '{{rule}}'}),
                      (x)-[:IN_VERSION]->(:TimetableVersion {id: '{{version}}'})
                OPTIONAL MATCH (x)-[:AFFECTS_LESSON]->(l:Lesson)
                WITH x, collect(l.id) AS lessons
                RETURN x.id AS violation, x.detail AS detail, lessons[0..4] AS lessons
                ORDER BY violation
                LIMIT 100"""),
            new Template("Regras e parâmetros", """
                MATCH (r:Rule)
                RETURN r.id AS id, r.description AS description, r.active AS active,
                       r.maxHours AS maxHours, r.earliestStartMin AS earliestStartMin, r.latestEndMin AS latestEndMin
                ORDER BY id"""),
            new Template("Alterar R6 (08:00–22:30)  [escreve]", """
                MATCH (r:Rule {id: 'R6'})
                SET r.earliestStartMin = 480, r.latestEndMin = 1350
                RETURN r.id AS id, r.earliestStartMin AS earliestStartMin, r.latestEndMin AS latestEndMin"""),
            new Template("Apagar violações de uma regra  [escreve]", """
                MATCH (x:Violation)-[:VIOLATES_RULE]->(:Rule {id: '{{rule}}'}),
                      (x)-[:IN_VERSION]->(:TimetableVersion {id: '{{version}}'})
                DETACH DELETE x"""),
            new Template("Recalcular R1 – lotação  [escreve]", """
                MATCH (ver:TimetableVersion {id: '{{version}}'}), (rule:Rule {id: 'R1', active: true})
                MATCH (sh:Shift)-[:HAS_LESSON]->(l:Lesson)-[:BELONGS_TO_VERSION]->(ver),
                      (l)-[:OCCURS_IN_ROOM]->(r:Room)
                WHERE r.capacityNormal IS NOT NULL AND sh.enrolled > r.capacityNormal
                MERGE (x:Violation {id: 'R1-' + ver.id + '-' + l.id})
                  SET x.detail = 'enrolled ' + sh.enrolled + ' > capacity ' + r.capacityNormal + ' in ' + r.name
                MERGE (x)-[:VIOLATES_RULE]->(rule)
                MERGE (x)-[:AFFECTS_LESSON]->(l)
                MERGE (x)-[:IN_VERSION]->(ver)"""),
            new Template("Recalcular R2 – sala duplicada  [escreve]", """
                MATCH (ver:TimetableVersion {id: '{{version}}'}), (rule:Rule {id: 'R2', active: true})
                MATCH (a:Lesson)-[:OCCURS_IN_ROOM]->(r:Room)<-[:OCCURS_IN_ROOM]-(b:Lesson)
                WHERE a.id < b.id AND a.date = b.date
                  AND a.startMin < b.endMin AND b.startMin < a.endMin
                  AND (a)-[:BELONGS_TO_VERSION]->(ver) AND (b)-[:BELONGS_TO_VERSION]->(ver)
                MERGE (x:Violation {id: 'R2-' + ver.id + '-' + a.id + '-' + b.id})
                  SET x.detail = 'room ' + r.name + ' double-booked on ' + toString(a.date)
                MERGE (x)-[:VIOLATES_RULE]->(rule)
                MERGE (x)-[:AFFECTS_LESSON]->(a)
                MERGE (x)-[:AFFECTS_LESSON]->(b)
                MERGE (x)-[:IN_VERSION]->(ver)"""),
            new Template("Recalcular R3 – turma sobreposta  [escreve]", """
                MATCH (ver:TimetableVersion {id: '{{version}}'}), (rule:Rule {id: 'R3', active: true})
                MATCH (s1:Shift)-[:HAS_CLASS]->(c:Class)<-[:HAS_CLASS]-(s2:Shift),
                      (s1)-[:HAS_LESSON]->(a:Lesson), (s2)-[:HAS_LESSON]->(b:Lesson)
                WHERE a.id < b.id AND a.date = b.date
                  AND a.startMin < b.endMin AND b.startMin < a.endMin
                  AND (a)-[:BELONGS_TO_VERSION]->(ver) AND (b)-[:BELONGS_TO_VERSION]->(ver)
                MERGE (x:Violation {id: 'R3-' + ver.id + '-' + c.code + '-' + a.id + '-' + b.id})
                  SET x.detail = 'class ' + c.code + ' has overlapping lessons on ' + toString(a.date)
                MERGE (x)-[:VIOLATES_RULE]->(rule)
                MERGE (x)-[:AFFECTS_LESSON]->(a)
                MERGE (x)-[:AFFECTS_LESSON]->(b)
                MERGE (x)-[:IN_VERSION]->(ver)"""),
            new Template("Recalcular R5 – passo 1: ligar aulas seguidas  [escreve]", """
                MATCH (uc:CurricularUnit)-[:HAS_SHIFT]->(s1:Shift)-[:HAS_LESSON]->(a:Lesson),
                      (uc)-[:HAS_SHIFT]->(s2:Shift)-[:HAS_LESSON]->(b:Lesson)
                WHERE a.id <> b.id AND a.date = b.date AND a.endMin = b.startMin
                  AND (s1 = s2 OR EXISTS { (s1)-[:HAS_CLASS]->(:Class)<-[:HAS_CLASS]-(s2) })
                MERGE (a)-[:FOLLOWED_BY]->(b)"""),
            new Template("Recalcular R5 – passo 2: blocos demasiado longos  [escreve]", """
                MATCH (ver:TimetableVersion {id: '{{version}}'}), (rule:Rule {id: 'R5', active: true})
                MATCH p = (first:Lesson)-[:FOLLOWED_BY*1..]->(last:Lesson)
                WHERE NOT ()-[:FOLLOWED_BY]->(first) AND NOT (last)-[:FOLLOWED_BY]->()
                WITH ver, rule, first, nodes(p) AS ls,
                     reduce(t = 0, x IN nodes(p) | t + x.durationMin) AS totalMin
                WHERE totalMin > rule.maxHours * 60
                MERGE (x:Violation {id: 'R5-' + ver.id + '-' + first.id})
                  SET x.detail = 'consecutive block of ' + toString(totalMin) + ' min'
                MERGE (x)-[:VIOLATES_RULE]->(rule)
                MERGE (x)-[:IN_VERSION]->(ver)
                WITH x, ls
                UNWIND ls AS l
                MERGE (x)-[:AFFECTS_LESSON]->(l)"""),
            new Template("Recalcular R6 – horário padrão  [escreve]", """
                MATCH (ver:TimetableVersion {id: '{{version}}'}), (rule:Rule {id: 'R6', active: true})
                MATCH (l:Lesson)-[:BELONGS_TO_VERSION]->(ver)
                WHERE l.startMin < rule.earliestStartMin OR l.endMin > rule.latestEndMin
                MERGE (x:Violation {id: 'R6-' + ver.id + '-' + l.id})
                  SET x.detail = l.startTime + '-' + l.endTime + ' is outside the standard slot'
                MERGE (x)-[:VIOLATES_RULE]->(rule)
                MERGE (x)-[:AFFECTS_LESSON]->(l)
                MERGE (x)-[:IN_VERSION]->(ver)"""),
            new Template("Recalcular R7 – característica da sala  [escreve]", """
                MATCH (ver:TimetableVersion {id: '{{version}}'}), (rule:Rule {id: 'R7', active: true})
                MATCH (l:Lesson)-[:BELONGS_TO_VERSION]->(ver),
                      (l)-[:REQUIRES_FEATURE]->(f:RoomFeature), (l)-[:OCCURS_IN_ROOM]->(r:Room)
                WHERE NOT (r)-[:HAS_FEATURE]->(f)
                MERGE (x:Violation {id: 'R7-' + ver.id + '-' + l.id})
                  SET x.detail = 'requested ' + f.name + ', room ' + r.name + ' does not have it'
                MERGE (x)-[:VIOLATES_RULE]->(rule)
                MERGE (x)-[:AFFECTS_LESSON]->(l)
                MERGE (x)-[:IN_VERSION]->(ver)""")
        ));

        g.put("Atribuição de salas", List.of(
            new Template("Aulas sem sala (com característica pedida)", """
                MATCH (l:Lesson)-[:REQUIRES_FEATURE]->(f:RoomFeature)
                WHERE NOT (l)-[:OCCURS_IN_ROOM]->(:Room)
                RETURN l.id AS lesson, f.name AS requestedFeature, toString(l.date) AS date, l.startTime AS start
                ORDER BY lesson
                LIMIT 100"""),
            new Template("Dados de uma aula", """
                MATCH (sh:Shift)-[:HAS_LESSON]->(l:Lesson {id: '{{lesson}}'})
                OPTIONAL MATCH (uc:CurricularUnit)-[:HAS_SHIFT]->(sh)
                OPTIONAL MATCH (l)-[:OCCURS_IN_ROOM]->(r:Room)
                OPTIONAL MATCH (l)-[:REQUIRES_FEATURE]->(f:RoomFeature)
                RETURN uc.name AS uc, sh.code AS shift, sh.enrolled AS enrolled, toString(l.date) AS date,
                       l.startTime AS start, l.endTime AS end, r.name AS room, r.capacityNormal AS capacity,
                       f.name AS requestedFeature
                LIMIT 1"""),
            new Template("Sugerir 5 salas para uma aula", """
                MATCH (l:Lesson {id: '{{lesson}}'})<-[:HAS_LESSON]-(sh:Shift),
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
                LIMIT 5"""),
            new Template("Lugares livres por sala (top 20)", """
                MATCH (sh:Shift)-[:HAS_LESSON]->(l:Lesson)-[:OCCURS_IN_ROOM]->(r:Room)
                WHERE r.capacityNormal IS NOT NULL
                RETURN r.name AS room, count(l) AS lessons, round(avg(r.capacityNormal - sh.enrolled), 1) AS avgFreeSeats
                ORDER BY lessons DESC
                LIMIT 20"""),
            new Template("Salas com uma característica", """
                MATCH (r:Room)-[:HAS_FEATURE]->(f:RoomFeature)
                WHERE f.name CONTAINS 'Arq'
                RETURN r.name AS room, r.capacityNormal AS capacity, collect(f.name) AS features
                ORDER BY room
                LIMIT 100""")
        ));

        g.put("Pedidos de mudança", List.of(
            new Template("Listar pedidos", """
                MATCH (q:RoomChangeRequest)-[:CONCERNS_LESSON]->(l:Lesson)
                OPTIONAL MATCH (q)-[:PROPOSES_ROOM]->(r:Room)
                OPTIONAL MATCH (l)-[:OCCURS_IN_ROOM]->(cur:Room)
                RETURN q.id AS request, q.status AS status, q.reason AS reason, l.id AS lesson,
                       cur.name AS currentRoom, r.name AS proposedRoom, q.previousRoom AS previousRoom,
                       toString(q.createdAt) AS createdAt
                ORDER BY q.createdAt DESC"""),
            new Template("Criar pedido  [escreve]", """
                MATCH (l:Lesson {id: '{{lesson}}'}), (r:Room {name: '{{room}}'})
                CREATE (q:RoomChangeRequest {id: 'REQ-' + substring(randomUUID(), 0, 8), reason: 'Motivo do pedido',
                                             status: 'OPEN', createdAt: datetime()})
                CREATE (q)-[:CONCERNS_LESSON]->(l)
                CREATE (q)-[:PROPOSES_ROOM]->(r)
                RETURN q.id AS id"""),
            new Template("Aprovar pedido (indicar o id)  [escreve]", """
                MATCH (q:RoomChangeRequest {id: 'REQ-XXXXXXXX', status: 'OPEN'})-[:CONCERNS_LESSON]->(l:Lesson),
                      (q)-[:PROPOSES_ROOM]->(newRoom:Room)
                OPTIONAL MATCH (l)-[old:OCCURS_IN_ROOM]->(oldRoom:Room)
                SET q.status = 'APPROVED', q.previousRoom = oldRoom.name, q.resolvedAt = datetime()
                DELETE old
                CREATE (l)-[:OCCURS_IN_ROOM]->(newRoom)
                RETURN q.id AS request, l.id AS lesson, q.previousRoom AS fromRoom, newRoom.name AS toRoom"""),
            new Template("Rejeitar pedido (indicar o id)  [escreve]", """
                MATCH (q:RoomChangeRequest {id: 'REQ-XXXXXXXX', status: 'OPEN'})
                SET q.status = 'REJECTED', q.resolvedAt = datetime()
                RETURN q.id AS request"""),
            new Template("Verificar uma aula (lotação e conflitos)", """
                MATCH (sh:Shift)-[:HAS_LESSON]->(l:Lesson {id: '{{lesson}}'})-[:OCCURS_IN_ROOM]->(r:Room)
                OPTIONAL MATCH (o:Lesson)-[:OCCURS_IN_ROOM]->(r)
                WHERE o.id <> l.id AND o.date = l.date AND o.startMin < l.endMin AND l.startMin < o.endMin
                RETURN l.id AS lesson, r.name AS room, r.capacityNormal >= sh.enrolled AS capacityOk,
                       count(o) AS clashingLessons""")
        ));

        g.put("Versões e métricas", List.of(
            new Template("Versões do horário", """
                MATCH (v:TimetableVersion)
                RETURN v.id AS id, v.author AS author, toString(v.date) AS date, v.description AS description
                ORDER BY id"""),
            new Template("Violações por versão e regra", """
                MATCH (x:Violation)-[:IN_VERSION]->(v:TimetableVersion), (x)-[:VIOLATES_RULE]->(r:Rule)
                RETURN v.id AS version, r.id AS rule, r.description AS description, count(x) AS violations
                ORDER BY version, rule"""),
            new Template("Criar nova versão derivada  [escreve]", """
                MATCH (base:TimetableVersion {id: '{{version}}'})
                MERGE (n:TimetableVersion {id: 'v2'})
                  SET n.author = 'grupo', n.date = date(), n.description = 'Versão derivada de {{version}}'
                MERGE (n)-[:DERIVED_FROM]->(base)
                RETURN n.id AS id, base.id AS derivedFrom"""),
            new Template("Totais da base de dados", """
                RETURN COUNT { (:Lesson) } AS lessons, COUNT { (:Room) } AS rooms,
                       COUNT { (:Violation) } AS violations, COUNT { (:RoomChangeRequest) } AS requests""")
        ));

        g.put("Visualização (grafo)", List.of(
            new Template("Violação → regra e aula → sala", """
                MATCH p1 = (x:Violation)-[:VIOLATES_RULE]->(:Rule {id: '{{rule}}'}),
                      p2 = (x)-[:AFFECTS_LESSON]->(l:Lesson)
                WITH p1, p2, l LIMIT 25
                OPTIONAL MATCH p3 = (l)-[:OCCURS_IN_ROOM]->(:Room)
                RETURN p1, p2, p3"""),
            new Template("Aula e o seu contexto", """
                MATCH p = (uc:CurricularUnit)-[:HAS_SHIFT]->(sh:Shift)-[:HAS_LESSON]->(l:Lesson {id: '{{lesson}}'})
                OPTIONAL MATCH p2 = (sh)-[:HAS_CLASS]->(:Class)
                OPTIONAL MATCH p3 = (l)-[:OCCURS_IN_ROOM]->(:Room)-[:IN_BUILDING]->(:Building)
                OPTIONAL MATCH p4 = (l)-[:REQUIRES_FEATURE]->(:RoomFeature)
                RETURN p, p2, p3, p4"""),
            new Template("Sala, edifício e características", """
                MATCH p = (r:Room {name: '{{room}}'})-[:IN_BUILDING]->(:Building)
                OPTIONAL MATCH p2 = (r)-[:HAS_FEATURE]->(:RoomFeature)
                RETURN p, p2"""),
            new Template("Cadeia de versões", """
                MATCH p = (:TimetableVersion)-[:DERIVED_FROM*1..]->(:TimetableVersion)
                RETURN p"""),
            new Template("Aulas encadeadas (R5)", """
                MATCH p = (a:Lesson)-[:FOLLOWED_BY*2..]->(b:Lesson)
                RETURN p
                LIMIT 25""")
        ));
        return g;
    }

    /** Substitui os marcadores pelos valores atuais dos campos da consola (aspas simples são escapadas). */
    public static String fill(String cypher, Map<String, String> values) {
        String out = cypher;
        for (Map.Entry<String, String> e : values.entrySet()) {
            out = out.replace("{{" + e.getKey() + "}}", e.getValue().replace("\\", "\\\\").replace("'", "\\'"));
        }
        return out;
    }

    /** Divide um texto com várias instruções em instruções individuais, ignorando ';' em texto e comentários. */
    public static List<String> split(String script) {
        List<String> statements = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int n = script.length();
        char quote = 0;
        for (int i = 0; i < n; i++) {
            char c = script.charAt(i);
            if (quote != 0) {
                cur.append(c);
                if (c == '\\' && i + 1 < n) {
                    cur.append(script.charAt(++i));
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '\'' || c == '"' || c == '`') {
                quote = c;
                cur.append(c);
            } else if (c == '/' && i + 1 < n && script.charAt(i + 1) == '/') {
                while (i < n && script.charAt(i) != '\n') i++;
                cur.append('\n');
            } else if (c == '/' && i + 1 < n && script.charAt(i + 1) == '*') {
                int end = script.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 1;
                cur.append(' ');
            } else if (c == ';') {
                add(statements, cur);
            } else {
                cur.append(c);
            }
        }
        add(statements, cur);
        return statements;
    }

    private static void add(List<String> list, StringBuilder cur) {
        String s = cur.toString().trim();
        if (!s.isEmpty()) {
            list.add(s);
        }
        cur.setLength(0);
    }

    /** Indica se a instrução parece alterar dados (para pedir confirmação antes de executar). */
    public static boolean writes(String statement) {
        String s = statement.replaceAll("'(\\\\.|[^'\\\\])*'|\"(\\\\.|[^\"\\\\])*\"", "''").toUpperCase();
        return s.matches("(?s).*\\b(CREATE|MERGE|DELETE|REMOVE|SET|DROP|LOAD\\s+CSV|FOREACH)\\b.*");
    }
}
