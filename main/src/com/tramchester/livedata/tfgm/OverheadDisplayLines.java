package com.tramchester.livedata.tfgm;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

// Live data lines are not same as timetable routes, see also Mapper
public enum OverheadDisplayLines {
    Altrincham("Altrincham"),
    Airport("Airport"),
    Bury("Bury"),
    Eccles("Eccles"),
    EastManchester("East Manchester"),
    OldhamAndRochdale("Oldham & Rochdale"),
    SouthManchester("South Manchester"),
    TraffordPark("Trafford Park"),
    UnknownLine("Unknown");

    static final Map<String, OverheadDisplayLines> map;
    static {
        map = new HashMap<>();
        Arrays.stream(values()).forEach(item -> map.put(item.name, item));
    }

    private final String name;

    OverheadDisplayLines(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public static OverheadDisplayLines parse(final String txt) {
        if (map.containsKey(txt)) {
            return map.get(txt);
        }
        return UnknownLine;
    }
}
