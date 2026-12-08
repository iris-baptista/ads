module com.example.ads {
    requires javafx.controls;
    requires javafx.fxml;
    requires javafx.web;

    requires org.controlsfx.controls;
    requires com.dlsc.formsfx;
    requires org.kordamp.ikonli.javafx;
    requires eu.hansolo.tilesfx;

    requires org.neo4j.driver;

    requires atlantafx.base;
    requires org.kordamp.ikonli.materialdesign2;

    opens com.example.ads to javafx.fxml;
    exports com.example.ads;
}