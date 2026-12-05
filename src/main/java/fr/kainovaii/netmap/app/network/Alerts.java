package fr.kainovaii.netmap.app.network;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalTime;

/**
 * Alerts go to one webhook (NETMAP_ALERT_WEBHOOK, set by the admin, never by a visitor): the JSON body carries both
 * "content" (Discord) and "text" (Slack, Mattermost, Rocket.Chat), so the same URL format works for all of them.
 */
public final class Alerts
{
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static volatile String last = "";

    private Alerts() {}

    private static String url()
    {
        String u = NetmapEnv.get("NETMAP_ALERT_WEBHOOK");
        return u.startsWith("http://") || u.startsWith("https://") ? u : "";
    }

    public static boolean configured() { return !url().isEmpty(); }

    /** What happened to the last alert, for the UI ("" if none was sent yet). */
    public static String lastStatus() { return last; }

    /** Sends in the background; never throws. */
    public static void send(String message)
    {
        String url = url();
        if (url.isEmpty()) return;
        String body = "{" + Json.field("content", message) + "," + Json.field("text", message) + "}";
        try
        {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.discarding()).whenComplete((res, err) -> {
                String when = LocalTime.now().withNano(0).toString();
                if (err != null) last = "failed at " + when + ": " + err.getClass().getSimpleName();
                else if (res.statusCode() / 100 == 2) last = "sent at " + when;
                else last = "failed at " + when + ": HTTP " + res.statusCode();
            });
        }
        catch (Exception e)
        {
            last = "failed: " + e.getClass().getSimpleName();
        }
    }
}
