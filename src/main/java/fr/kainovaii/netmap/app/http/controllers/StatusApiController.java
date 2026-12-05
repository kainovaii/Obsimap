package fr.kainovaii.netmap.app.http.controllers;

import com.obsidian.core.database.DB;
import com.obsidian.core.http.controller.BaseController;
import com.obsidian.core.http.controller.annotations.Controller;
import com.obsidian.core.routing.methods.GET;
import fr.kainovaii.netmap.app.models.Device;
import fr.kainovaii.netmap.app.models.StatusEvent;
import fr.kainovaii.netmap.app.network.Availability;
import fr.kainovaii.netmap.app.network.Checks;
import fr.kainovaii.netmap.app.network.DeviceKind;
import fr.kainovaii.netmap.app.network.Groups;
import fr.kainovaii.netmap.app.network.HostStatus;
import fr.kainovaii.netmap.app.network.Json;
import fr.kainovaii.netmap.app.network.NetmapEnv;
import fr.kainovaii.netmap.app.repository.DeviceRepository;
import fr.kainovaii.netmap.app.repository.StatusEventRepository;
import spark.Request;
import spark.Response;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

/**
 * Public JSON view of the status page: same data as /status, for other tools to poll.
 * Only devices marked public are exposed, and never their IP or MAC.
 *
 *   GET /status.json
 *   { generated_at, overall, services_down, services: [...], incidents: [...] }
 */
@Controller
public class StatusApiController extends BaseController
{
    private static final int MAX_INCIDENTS = 20;

    private final DeviceRepository devices = new DeviceRepository();
    private final StatusEventRepository events = new StatusEventRepository();

    @GET(value = "/status.json", name = "netmap.status.json")
    private Object statusJson(Request req, Response res)
    {
        res.type("application/json; charset=utf-8");
        res.header("Access-Control-Allow-Origin", "*");
        res.header("Cache-Control", "no-store");

        long now = System.currentTimeMillis();
        List<Device> publics = new ArrayList<>();
        for (List<Device> members : Groups.ordered(DB.withConnection(devices::findAll)).values()) publics.addAll(members);

        boolean anyKnown = false, anyDown = false;
        int down = 0;
        StringJoiner services = new StringJoiner(",", "[", "]");

        for (Device d : publics)
        {
            String key = Checks.keyOf(d);
            String status = HostStatus.of(key);
            if (!"unknown".equals(status) && !"none".equals(status)) anyKnown = true;
            if ("down".equals(status)) { anyDown = true; down++; }

            List<StatusEvent> evs = DB.withConnection(() -> events.forDevice(d.id()));
            Availability.Stats day = Availability.stats(evs, now, Availability.DAY);
            Availability.Stats week = Availability.stats(evs, now, 7 * Availability.DAY);
            StatusEvent last = evs.isEmpty() ? null : evs.get(evs.size() - 1);

            StringJoiner s = new StringJoiner(",", "{", "}");
            s.add(Json.field("name", d.getName()));
            s.add(Json.field("group", d.getGroupLabel()));
            s.add(Json.field("kind", DeviceKind.of(d.getKind()).label));
            s.add(Json.field("description", d.getNote()));
            s.add(Json.field("status", status));
            s.add(Json.field("check", Checks.label(d)));
            s.add(Json.number("uptime_24h", day.percent(), day.percent() >= 0));
            s.add(Json.number("uptime_7d", week.percent(), week.percent() >= 0));
            s.add(Json.field("outages_7d", week.outages()));
            s.add(Json.field("downtime_7d_seconds", week.downMs() / 1000));
            s.add(Json.raw("since", last == null ? "null" : Json.str(Instant.ofEpochMilli(last.ts()).toString())));
            services.add(s.toString());
        }

        // incidents on public devices, newest first
        Map<Long, String> names = new HashMap<>();
        for (Device d : publics) names.put(d.id(), d.getName());
        List<String> rows = new ArrayList<>();
        if (!names.isEmpty())
        {
            Map<Long, StatusEvent> previous = new HashMap<>();
            for (StatusEvent e : DB.withConnection(events::findAll))
            {
                String name = names.get(e.deviceId());
                StatusEvent prev = previous.put(e.deviceId(), e);
                if (name == null) continue;
                boolean up = "up".equals(e.getStatus());
                boolean recovery = up && prev != null && "down".equals(prev.getStatus());

                StringJoiner i = new StringJoiner(",", "{", "}");
                i.add(Json.field("at", Instant.ofEpochMilli(e.ts()).toString()));
                i.add(Json.field("service", name));
                i.add(Json.field("status", e.getStatus()));
                i.add(Json.raw("downtime_seconds", recovery ? String.valueOf((e.ts() - prev.ts()) / 1000) : "null"));
                rows.add(i.toString());
            }
        }
        StringJoiner incidents = new StringJoiner(",", "[", "]");
        for (int i = rows.size() - 1; i >= 0 && incidents.length() < 100_000; i--) incidents.add(rows.get(i));

        StringJoiner root = new StringJoiner(",", "{", "}");
        root.add(Json.field("name", NetmapEnv.get("NETMAP_SITE_TITLE").isBlank() ? "Network" : NetmapEnv.get("NETMAP_SITE_TITLE")));
        root.add(Json.field("generated_at", Instant.ofEpochMilli(now).toString()));
        root.add(Json.field("overall", !anyKnown ? "unknown" : anyDown ? "down" : "operational"));
        root.add(Json.field("services_total", publics.size()));
        root.add(Json.field("services_down", down));
        root.add(Json.raw("services", services.toString()));
        root.add(Json.raw("incidents", incidents.toString()));
        return root.toString();
    }
}
