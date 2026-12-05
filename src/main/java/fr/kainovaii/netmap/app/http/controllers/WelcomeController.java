package fr.kainovaii.netmap.app.http.controllers;

import com.obsidian.core.database.DB;
import com.obsidian.core.http.controller.BaseController;
import com.obsidian.core.http.controller.annotations.Controller;
import com.obsidian.core.routing.methods.GET;
import fr.kainovaii.netmap.app.models.Device;
import fr.kainovaii.netmap.app.models.StatusEvent;
import fr.kainovaii.netmap.app.network.Availability;
import fr.kainovaii.netmap.app.network.Checks;
import fr.kainovaii.netmap.app.network.HostStatus;
import fr.kainovaii.netmap.app.network.NetmapEnv;
import fr.kainovaii.netmap.app.repository.DeviceRepository;
import fr.kainovaii.netmap.app.repository.StatusEventRepository;
import spark.Request;
import spark.Response;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Public landing page of the network. No login: it only shows counters and the free-form info block from the .env,
 * never IPs or private devices.
 *
 *   NETMAP_SITE_TITLE=My Network
 *   NETMAP_SITE_INTRO=One paragraph about this network.
 *   NETMAP_NET_INFO=ASN=AS212345|IPv4=192.0.2.0/24|IPv6=2001:db8::/32|Location=Oleron, FR
 */
@Controller
public class WelcomeController extends BaseController
{
    private final DeviceRepository devices = new DeviceRepository();
    private final StatusEventRepository events = new StatusEventRepository();

    @GET(value = "/", name = "netmap.welcome")
    private Object welcome(Request req, Response res)
    {
        long now = System.currentTimeMillis();
        List<Device> all = DB.withConnection(devices::findAll);

        int publicCount = 0, downCount = 0;
        double uptimeSum = 0;
        int uptimeN = 0;
        for (Device d : all)
        {
            if (!d.isPublic()) continue;
            publicCount++;
            String key = Checks.keyOf(d);
            if (!key.isEmpty() && "down".equals(HostStatus.of(key))) downCount++;

            List<StatusEvent> evs = DB.withConnection(() -> events.forDevice(d.id()));
            Availability.Stats day = Availability.stats(evs, now, Availability.DAY);
            if (day.percent() >= 0) { uptimeSum += day.percent(); uptimeN++; }
        }

        // incidents started in the last 7 days, public devices only
        int recentIncidents = 0;
        long from = now - 7 * Availability.DAY;
        for (Device d : all)
        {
            if (!d.isPublic()) continue;
            for (StatusEvent e : DB.withConnection(() -> events.forDevice(d.id())))
            {
                if (e.ts() >= from && "down".equals(e.getStatus())) recentIncidents++;
            }
        }

        Map<String, Object> model = new LinkedHashMap<>();
        model.put("title", or(NetmapEnv.get("NETMAP_SITE_TITLE"), "Network"));
        model.put("intro", NetmapEnv.get("NETMAP_SITE_INTRO"));
        model.put("hasIntro", !NetmapEnv.get("NETMAP_SITE_INTRO").isBlank());
        model.put("info", parseInfo(NetmapEnv.get("NETMAP_NET_INFO")));
        model.put("hasInfo", !parseInfo(NetmapEnv.get("NETMAP_NET_INFO")).isEmpty());
        model.put("deviceCount", all.size());
        model.put("publicCount", publicCount);
        model.put("uptime", uptimeN == 0 ? "—" : Availability.percent(uptimeSum / uptimeN));
        model.put("incidents", recentIncidents);
        model.put("allUp", downCount == 0 && publicCount > 0);
        model.put("anyDown", downCount > 0);
        model.put("downCount", downCount);
        model.put("noPublic", publicCount == 0);
        return render("welcome.html", model);
    }

    /** "ASN=AS1|IPv4=x" -> [{label, value}] */
    private static List<Map<String, Object>> parseInfo(String raw)
    {
        List<Map<String, Object>> out = new ArrayList<>();
        if (raw == null || raw.isBlank()) return out;
        for (String part : raw.split("\\|"))
        {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", part.substring(0, eq).trim());
            m.put("value", part.substring(eq + 1).trim());
            out.add(m);
        }
        return out;
    }

    private static String or(String v, String fallback) { return v == null || v.isBlank() ? fallback : v; }
}
