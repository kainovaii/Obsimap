package fr.kainovaii.netmap.app.network;

import java.nio.file.Files;
import java.nio.file.Path;

/** Settings: the process environment first, then a .env file in the working directory (KEY=VALUE lines). */
public final class NetmapEnv
{
    private NetmapEnv() {}

    public static String get(String key)
    {
        String v = System.getenv(key);
        if (v != null && !v.isBlank()) return v.trim();
        try
        {
            Path file = Path.of(".env");
            if (Files.isRegularFile(file))
            {
                for (String line : Files.readAllLines(file))
                {
                    String l = line.trim();
                    if (l.isEmpty() || l.startsWith("#")) continue;
                    int eq = l.indexOf('=');
                    if (eq <= 0 || !l.substring(0, eq).trim().equals(key)) continue;
                    String val = l.substring(eq + 1).trim();
                    if (val.length() >= 2 && (val.startsWith("\"") && val.endsWith("\"") || val.startsWith("'") && val.endsWith("'")))
                        val = val.substring(1, val.length() - 1);
                    return val;
                }
            }
        }
        catch (Exception ignored) {}
        return "";
    }

    public static int getInt(String key, int def)
    {
        try { return Integer.parseInt(get(key)); }
        catch (NumberFormatException e) { return def; }
    }
}
