package fr.kainovaii.netmap.app.http.controllers;

import com.obsidian.core.database.DB;
import com.obsidian.core.http.controller.BaseController;
import com.obsidian.core.http.controller.annotations.Controller;
import com.obsidian.core.routing.methods.GET;
import fr.kainovaii.netmap.app.models.Device;
import fr.kainovaii.netmap.app.models.StatusEvent;
import fr.kainovaii.netmap.app.network.Availability;
import fr.kainovaii.netmap.app.network.DeviceKind;
import fr.kainovaii.netmap.app.network.Groups;
import fr.kainovaii.netmap.app.network.Checks;
import fr.kainovaii.netmap.app.network.HostStatus;
import fr.kainovaii.netmap.app.repository.DeviceRepository;
import fr.kainovaii.netmap.app.repository.StatusEventRepository;
import spark.Request;
import spark.Response;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Public status page: no @RequireLogin, no LiveComponent (no CSRF needed), refreshed via HTML meta tag. */
@Controller
public class StatusController extends BaseController
{
    private static final int MAX_INCIDENTS = 10;

    private final DeviceRepository devices = new DeviceRepository();
    private final StatusEventRepository events = new StatusEventRepository();

    @GET(value = "/status", name = "netmap.status")
    private Object status(Request req, Response res)
    {
        LinkedHashMap<String, List<Device>> byGroup = Groups.ordered(DB.withConnection(devices::findAll));
        List<Device> publics = new ArrayList<>();
        for (List<Device> members : byGroup.values()) publics.addAll(members);
        long now = System.currentTimeMillis();

        // overall banner
        boolean anyKnown = false, anyDown = false;
        int down = 0;
        for (Device d : publics)
        {
            String key = Checks.keyOf(d);
            if (key.isEmpty()) continue;
            String st = HostStatus.of(key);
            if (!"unknown".equals(st)) anyKnown = true;
            if ("down".equals(st)) { anyDown = true; down++; }
        }
        String overall = !anyKnown ? "unknown" : anyDown ? "down" : "operational";

        // services, already grouped and ordered by Groups.ordered
        LinkedHashMap<String, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        for (Device d : publics)
        {
            String key = Checks.keyOf(d);
            String status = HostStatus.of(key);
            List<StatusEvent> evs = DB.withConnection(() -> events.forDevice(d.id()));
            Availability.Stats day = Availability.stats(evs, now, Availability.DAY);
            Availability.Stats week = Availability.stats(evs, now, 7 * Availability.DAY);

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", d.getName());
            m.put("badge", DeviceKind.of(d.getKind()).badge);
            m.put("kind", DeviceKind.of(d.getKind()).label);
            m.put("note", d.getNote());
            m.put("status", status);
            m.put("hasHistory", !evs.isEmpty());
            m.put("up24", Availability.percent(day.percent()));
            m.put("up7", Availability.percent(week.percent()));
            m.put("timeline", evs.isEmpty() ? List.of() : Availability.timeline(evs, now));

            grouped.computeIfAbsent(d.getGroupLabel(), k -> new ArrayList<>()).add(m);
        }

        List<Map<String, Object>> groups = new ArrayList<>();
        for (Map.Entry<String, List<Map<String, Object>>> e : grouped.entrySet())
        {
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("name", e.getKey());
            g.put("services", e.getValue());
            groups.add(g);
        }

        // incidents on public devices
        Map<Long, String> publicNames = new HashMap<>();
        for (Device d : publics) publicNames.put(d.id(), d.getName());
        List<Map<String, Object>> incidents = new ArrayList<>();
        if (!publicNames.isEmpty())
        {
            List<StatusEvent> all = DB.withConnection(events::findAll);
            Map<Long, StatusEvent> previous = new HashMap<>();
            List<Map<String, Object>> rows = new ArrayList<>();
            for (StatusEvent e : all)
            {
                String name = publicNames.get(e.deviceId());
                StatusEvent prev = previous.put(e.deviceId(), e);
                if (name == null) continue;
                boolean up = "up".equals(e.getStatus());
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("when", Availability.when(e.ts()));
                m.put("device", name);
                m.put("up", up);
                boolean recovery = up && prev != null && "down".equals(prev.getStatus());
                m.put("recovery", recovery);
                m.put("duration", recovery ? Availability.duration(e.ts() - prev.ts()) : "");
                rows.add(m);
            }
            for (int i = rows.size() - 1; i >= 0 && incidents.size() < MAX_INCIDENTS; i--) incidents.add(rows.get(i));
        }

        Map<String, Object> model = new LinkedHashMap<>();
        model.put("overall", overall);
        model.put("downCount", down);
        model.put("updatedAt", Availability.when(now));
        model.put("hasServices", !publics.isEmpty());
        model.put("groups", groups);
        model.put("incidents", incidents);
        model.put("hasIncidents", !incidents.isEmpty());
        return render("status/index.html", model);
    }
}
