package fr.kainovaii.netmap.app.network;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Kinds of devices: key stored in the DB, short badge shown on the map, order used inside a layer. */
public enum DeviceKind
{
    INTERNET("internet", "Internet", "NET", 0),
    FIREWALL("firewall", "Firewall", "FW", 1),
    ROUTER("router", "Router", "RTR", 2),
    SWITCH("switch", "Switch", "SW", 3),
    AP("ap", "Access point", "AP", 4),
    SERVER("server", "Server", "SRV", 5),
    VM("vm", "VM", "VM", 6),
    CONTAINER("container", "Container", "CT", 7),
    PC("pc", "Computer", "PC", 8),
    IOT("iot", "IoT", "IOT", 9),
    OTHER("other", "Other", "...", 10);

    public final String key;
    public final String label;
    public final String badge;
    public final int rank;

    DeviceKind(String key, String label, String badge, int rank)
    {
        this.key = key;
        this.label = label;
        this.badge = badge;
        this.rank = rank;
    }

    public static DeviceKind of(String key)
    {
        for (DeviceKind k : values()) if (k.key.equals(key)) return k;
        return OTHER;
    }

    public static boolean valid(String key)
    {
        for (DeviceKind k : values()) if (k.key.equals(key)) return true;
        return false;
    }

    /** For the template: [{key, label}] in display order. */
    public static List<Map<String, Object>> options()
    {
        java.util.ArrayList<Map<String, Object>> out = new java.util.ArrayList<>();
        for (DeviceKind k : values())
        {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", k.key);
            m.put("label", k.label);
            out.add(m);
        }
        return out;
    }
}
