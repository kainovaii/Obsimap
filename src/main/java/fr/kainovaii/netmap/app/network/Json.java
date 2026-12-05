package fr.kainovaii.netmap.app.network;

/** Minimal JSON writing helpers: enough for the alert payloads and /status.json, with no dependency. */
public final class Json
{
    private Json() {}

    /** A JSON string literal, quotes included, every control character escaped. */
    public static String str(String s)
    {
        if (s == null) return "null";
        StringBuilder b = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++)
        {
            char c = s.charAt(i);
            switch (c)
            {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                case '\b' -> b.append("\\b");
                case '\f' -> b.append("\\f");
                default ->
                {
                    if (c < 0x20 || c == 0x7f) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        return b.append('"').toString();
    }

    /** "key": value, with the key quoted and the value written as given. */
    public static String raw(String key, String value)
    {
        return str(key) + ":" + value;
    }

    /** "key": "value" */
    public static String field(String key, String value)
    {
        return str(key) + ":" + str(value);
    }

    public static String field(String key, long value)
    {
        return str(key) + ":" + value;
    }

    public static String field(String key, boolean value)
    {
        return str(key) + ":" + value;
    }

    /** A number, or null when it is not available. */
    public static String number(String key, double value, boolean present)
    {
        return str(key) + ":" + (present ? String.format(java.util.Locale.ROOT, "%.2f", value) : "null");
    }
}
