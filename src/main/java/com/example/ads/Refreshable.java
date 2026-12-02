package com.example.ads;

/** Separador que sabe recarregar os seus dados a partir do Neo4j. */
public interface Refreshable {
    void refresh();
}
