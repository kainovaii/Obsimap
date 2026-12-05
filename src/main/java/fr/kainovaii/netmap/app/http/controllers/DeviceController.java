package fr.kainovaii.netmap.app.http.controllers;

import com.obsidian.core.database.DB;
import com.obsidian.core.http.controller.BaseController;
import com.obsidian.core.http.controller.annotations.Controller;
import com.obsidian.core.routing.methods.GET;
import com.obsidian.core.routing.methods.POST;
import com.obsidian.core.security.csrf.annotations.CsrfProtect;
import com.obsidian.core.security.user.RequireLogin;
import fr.kainovaii.netmap.app.models.Device;
import fr.kainovaii.netmap.app.models.Link;
import fr.kainovaii.netmap.app.network.Checks;
import fr.kainovaii.netmap.app.network.DeviceKind;
import fr.kainovaii.netmap.app.network.Groups;
import fr.kainovaii.netmap.app.network.HostStatus;
import fr.kainovaii.netmap.app.repository.DeviceRepository;
import fr.kainovaii.netmap.app.repository.LinkRepository;
import fr.kainovaii.netmap.app.repository.StatusEventRepository;
import spark.Request;
import spark.Response;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Devices: the full list, and one form per device on its own page (no cramped side panel). */
@Controller
@RequireLogin
public class DeviceController extends BaseController
{
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9][A-Za-z0-9.:_-]{0,251}");
    private static final Pattern MAC = Pattern.compile("([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}");

    private final DeviceRepository devices = new DeviceRepository();
    private final LinkRepository links = new LinkRepository();
    private final StatusEventRepository events = new StatusEventRepository();

    // ───────────────────────── list ─────────────────────────

    @GET(value = "/devices", name = "netmap.devices")
    private Object list(Request req, Response res)
    {
        List<Device> all = DB.withConnection(devices::findAll);
        LinkedHashMap<String, List<Device>> grouped = Groups.ordered(all);

        List<Map<String, Object>> groups = new ArrayList<>();
        int gi = 0;
        for (Map.Entry<String, List<Device>> e : grouped.entrySet())
        {
            List<Map<String, Object>> rows = new ArrayList<>();
            List<Device> members = e.getValue();
            for (int i = 0; i < members.size(); i++)
            {
                Map<String, Object> m = row(members.get(i));
                m.put("first", i == 0);
                m.put("last", i == members.size() - 1);
                rows.add(m);
            }
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("label", e.getKey());
            g.put("devices", rows);
            g.put("count", rows.size());
            g.put("first", gi == 0);
            g.put("last", gi == grouped.size() - 1);
            groups.add(g);
            gi++;
        }

        List<Map<String, Object>> others = new ArrayList<>();
        for (Device d : Groups.privateOnes(all)) others.add(row(d));

        Map<String, Object> model = new LinkedHashMap<>();
        model.put("nav", "devices");
        model.put("groups", groups);
        model.put("hasGroups", !groups.isEmpty());
        model.put("others", others);
        model.put("hasOthers", !others.isEmpty());
        model.put("hasDevices", !all.isEmpty());
        model.put("count", all.size());
        return render("devices/list.html", model);
    }

    private Map<String, Object> row(Device d)
    {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(d.id()));
        m.put("name", d.getName());
        m.put("badge", DeviceKind.of(d.getKind()).badge);
        m.put("kind", DeviceKind.of(d.getKind()).label);
        m.put("ip", d.getIp());
        m.put("check", Checks.label(d));
        m.put("monitored", d.isMonitored());
        m.put("status", HostStatus.of(Checks.keyOf(d)));
        m.put("first", true);
        m.put("last", true);
        return m;
    }

    // ───────────────────────── form ─────────────────────────

    @GET(value = "/devices/new", name = "netmap.devices.new")
    private Object create(Request req, Response res)
    {
        return render("devices/form.html", form(null));
    }

    @GET(value = "/devices/:id", name = "netmap.devices.edit")
    private Object edit(Request req, Response res)
    {
        // whichever of the two routes Spark matched first, "new" always means the creation form
        String id = req.params(":id");
        if ("new".equals(id)) return render("devices/form.html", form(null));

        Device d = find(id);
        if (d == null) { res.redirect("/devices"); return ""; }
        return render("devices/form.html", form(d));
    }

    private Map<String, Object> form(Device d)
    {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nav", "devices");
        m.put("editing", d != null);
        m.put("id", d == null ? "" : String.valueOf(d.id()));
        m.put("action", d == null ? "/devices" : "/devices/" + d.id());
        m.put("name", d == null ? "" : d.getName());
        m.put("ip", d == null ? "" : d.getIp());
        m.put("mac", d == null ? "" : d.getMac());
        m.put("note", d == null ? "" : d.getNote());
        m.put("group", d == null ? "" : d.getGroup());
        m.put("isPublic", d != null && d.isPublic());

        // one list for the kind radios
        List<Map<String, Object>> kinds = DeviceKind.options();
        String current = d == null ? "other" : d.getKind();
        for (Map<String, Object> k : kinds) k.put("active", k.get("key").equals(current));
        m.put("kinds", kinds);

        // check mode merges "monitored" and "check_type": off / ping / tcp / http
        String mode = d == null ? "ping" : !d.isMonitored() ? "off" : d.getCheckType();
        m.put("checkMode", mode);
        m.put("isOff", "off".equals(mode));
        m.put("isPing", "ping".equals(mode));
        m.put("isTcp", "tcp".equals(mode));
        m.put("isHttp", "http".equals(mode));
        m.put("checkTarget", d == null ? "" : d.getCheckTarget());

        // live state, shown while editing
        if (d != null)
        {
            String key = Checks.keyOf(d);
            m.put("status", HostStatus.of(key));
            m.put("detail", HostStatus.detail(key));
            m.put("linkCount", linkCount(d.id()));
        }
        else
        {
            m.put("status", "none");
            m.put("detail", "");
            m.put("linkCount", 0);
        }
        return m;
    }

    // ───────────────────────── save ─────────────────────────

    @POST("/devices")
    @CsrfProtect
    private Object store(Request req, Response res)
    {
        return save(req, res, null);
    }

    @POST("/devices/:id")
    @CsrfProtect
    private Object update(Request req, Response res)
    {
        Device d = find(req.params(":id"));
        if (d == null) { res.redirect("/devices"); return ""; }
        return save(req, res, d);
    }

    private Object save(Request req, Response res, Device existing)
    {
        String back = existing == null ? "/devices/new" : "/devices/" + existing.id();

        String name = trim(req.queryParams("name"));
        String kind = trim(req.queryParams("kind"));
        String ip = trim(req.queryParams("ip"));
        String mac = trim(req.queryParams("mac")).toLowerCase().replace('-', ':');
        String note = trim(req.queryParams("note"));
        String group = trim(req.queryParams("group"));
        String mode = trim(req.queryParams("check_mode"));
        String target = trim(req.queryParams("check_target"));
        boolean pub = req.queryParams("public") != null;

        if (name.isEmpty() || name.length() > 60) return redirectWithError("Name is required (60 characters max).", back).toString();
        if (!DeviceKind.valid(kind)) kind = "other";
        if (!ip.isEmpty() && !HOST.matcher(ip).matches()) return redirectWithError("Invalid IP or host name.", back).toString();
        if (!mac.isEmpty() && !MAC.matcher(mac).matches()) return redirectWithError("Invalid MAC (aa:bb:cc:dd:ee:ff).", back).toString();
        if (note.length() > 200) return redirectWithError("Note is too long (200 characters max).", back).toString();

        if (!List.of("off", "ping", "tcp", "http").contains(mode)) mode = "ping";
        if (mode.equals("tcp"))
        {
            try { int port = Integer.parseInt(target); if (port < 1 || port > 65535) throw new NumberFormatException(); }
            catch (NumberFormatException e) { return redirectWithError("TCP port must be a number between 1 and 65535.", back).toString(); }
        }
        if (mode.equals("http") && !target.startsWith("http://") && !target.startsWith("https://"))
            return redirectWithError("HTTP check needs a full URL (http:// or https://).", back).toString();

        boolean monitored = !mode.equals("off");
        String checkType = mode.equals("off") ? "ping" : mode;
        String checkTarget = mode.equals("tcp") || mode.equals("http") ? target : "";

        final String fName = name, fKind = kind, fIp = ip, fMac = mac, fNote = note, fGroup = group,
                fType = checkType, fTarget = checkTarget;
        // a device joining a group goes last in it; a brand new group goes last on the page
        int[] slot = DB.withConnection(() -> Groups.slotIn(devices.findAll(), fGroup.isEmpty() ? "Services" : fGroup));
        boolean sameGroup = existing != null && existing.isPublic() == pub && existing.getGroup().equals(fGroup);
        final int fPos = sameGroup ? existing.getPosition() : slot[0];
        final int fGroupPos = sameGroup ? existing.getGroupPosition() : slot[1];
        final boolean fMon = monitored, fPub = pub;

        if (existing == null)
        {
            Device d = DB.withConnection(() -> devices.create(fName, fKind, fIp, fMac, fNote, fMon, fPub, fGroup, fType, fTarget, fPos, fGroupPos));
            res.redirect("/devices/" + d.id());
        }
        else
        {
            DB.withConnection(() -> { devices.update(existing, fName, fKind, fIp, fMac, fNote, fMon, fPub, fGroup, fType, fTarget, fPos, fGroupPos); return null; });
            res.redirect("/devices/" + existing.id());
        }
        return "";
    }

    /** Moves one device inside its own group. */
    @POST("/devices/:id/move")
    @CsrfProtect
    private Object move(Request req, Response res)
    {
        Device d = find(req.params(":id"));
        boolean up = "up".equals(req.queryParams("dir"));
        if (d != null && ("up".equals(req.queryParams("dir")) || "down".equals(req.queryParams("dir"))))
        {
            DB.withConnection(() -> {
                apply(Groups.moveDevice(devices.findAll(), d.id(), up));
                return null;
            });
        }
        res.redirect("/devices");
        return "";
    }

    /** Moves a whole group, members included. */
    @POST("/devices/group/move")
    @CsrfProtect
    private Object moveGroup(Request req, Response res)
    {
        String label = trim(req.queryParams("group"));
        boolean up = "up".equals(req.queryParams("dir"));
        if (!label.isEmpty() && ("up".equals(req.queryParams("dir")) || "down".equals(req.queryParams("dir"))))
        {
            DB.withConnection(() -> {
                apply(Groups.moveGroup(devices.findAll(), label, up));
                return null;
            });
        }
        res.redirect("/devices");
        return "";
    }

    /** Saves only the devices whose numbers changed. */
    private void apply(LinkedHashMap<String, List<Device>> groups)
    {
        if (groups == null) return;
        for (Device d : Groups.renumber(groups)) devices.setOrder(d, d.getPosition(), d.getGroupPosition());
    }

    @POST("/devices/:id/delete")
    @CsrfProtect
    private Object destroy(Request req, Response res)
    {
        Device d = find(req.params(":id"));
        if (d != null)
        {
            DB.withConnection(() -> {
                links.removeAllOf(d.id());
                events.removeAllOf(d.id());
                d.delete();
                return null;
            });
        }
        res.redirect("/devices");
        return "";
    }

    // ───────────────────────── helpers ─────────────────────────

    private Device find(String raw)
    {
        long id;
        try { id = Long.parseLong(raw == null ? "" : raw.trim()); }
        catch (NumberFormatException e) { return null; }
        return id <= 0 ? null : DB.withConnection(() -> devices.findById(id));
    }

    private int linkCount(long deviceId)
    {
        int n = 0;
        for (Link l : DB.withConnection(links::findAll)) if (l.a() == deviceId || l.b() == deviceId) n++;
        return n;
    }

    private static String trim(String v) { return v == null ? "" : v.trim(); }
}
