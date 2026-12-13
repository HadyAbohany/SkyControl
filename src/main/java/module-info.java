module skycontrol {
    requires javafx.controls;
    requires com.google.gson;
    exports skycontrol.ui to javafx.graphics;
    opens skycontrol.storage to com.google.gson;
    opens skycontrol.simulation to com.google.gson;
}
