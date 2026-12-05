package fr.kainovaii.netmap.app.network;

import fr.kainovaii.netmap.app.models.Device;

/** How a device reaches its status check: ping, tcp:PORT or http:URL. */
public final class Checks
{
    private Checks() {}

    /** Stable cache key for a device's check target; "" when the device cannot be checked. */
    public static String keyOf(Device d)
    {
        if (d == null || !d.isMonitored()) return "";
        String type = d.getCheckType();
        String target = d.getCheckTarget();
        return switch (type)
        {
            case "tcp" -> d.getIp().isEmpty() || target.isBlank() ? "" : "tcp:" + d.getIp() + ":" + target.trim();
            case "http" -> target.isBlank() ? "" : "http:" + target.trim();
            default -> d.getIp().isEmpty() ? "" : "ping:" + d.getIp();
        };
    }

    /** Human label for the check configured on a device: "ping", "tcp:443", "http <url>"… */
    public static String label(Device d)
    {
        if (d == null) return "";
        return switch (d.getCheckType())
        {
            case "tcp" -> "tcp:" + d.getCheckTarget();
            case "http" -> "http " + d.getCheckTarget();
            default -> "ping";
        };
    }
}
