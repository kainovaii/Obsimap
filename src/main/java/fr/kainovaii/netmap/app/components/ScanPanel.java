package fr.kainovaii.netmap.app.components;

import com.obsidian.core.database.DB;
import com.obsidian.core.livecomponents.annotations.Action;
import com.obsidian.core.livecomponents.annotations.LiveComponentImpl;
import com.obsidian.core.livecomponents.annotations.State;
import com.obsidian.core.livecomponents.core.LiveComponent;
import com.obsidian.core.security.auth.Auth;
import fr.kainovaii.netmap.app.models.Device;
import fr.kainovaii.netmap.app.network.NetworkScanner;
import fr.kainovaii.netmap.app.repository.DeviceRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Progress of the running scan and the hosts it found; the scan itself is started by DiscoveryController. */
@LiveComponentImpl
public class ScanPanel extends LiveComponent
{
    @State private int tick = 0;

    private final DeviceRepository devices = new DeviceRepository();

    private static boolean allowed()
    {
        try { return Auth.user() != null; }
        catch (Exception e) { return false; }
    }

    @Action
    public void refresh() { tick++; }

    @Action
    public void add(String ip)
    {
        if (!allowed()) return;
        for (NetworkScanner.Found f : NetworkScanner.snapshot().found())
        {
            if (!f.ip().equals(ip)) continue;
            Device known = DB.withConnection(() -> devices.findByIp(ip));
            if (known != null) return;
            String name = f.host().isEmpty() ? f.ip() : f.host().split("\\.")[0];
            DB.withConnection(() -> devices.create(name, "other", f.ip(), f.mac(), "", true, false));
            return;
        }
    }

    @Action
    public void addAll()
    {
        if (!allowed()) return;
        for (NetworkScanner.Found f : NetworkScanner.snapshot().found()) add(f.ip());
    }

    public boolean isRunning() { return NetworkScanner.snapshot().running(); }
    public int getPercent() { return NetworkScanner.snapshot().percent(); }
    public boolean isHasResults() { return !NetworkScanner.snapshot().found().isEmpty(); }
    public String getScanError() { String e = NetworkScanner.snapshot().error(); return e == null ? "" : e; }
    public int getFoundCount() { return NetworkScanner.snapshot().found().size(); }

    /** Hosts found: [{ip, mac, host, known}]. */
    public List<Map<String, Object>> getFound()
    {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!allowed()) return out;
        for (NetworkScanner.Found f : NetworkScanner.snapshot().found())
        {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ip", f.ip());
            m.put("mac", f.mac());
            m.put("host", f.host());
            m.put("known", DB.withConnection(() -> devices.findByIp(f.ip())) != null);
            out.add(m);
        }
        return out;
    }

    @Override
    public String template() { return "components/scan-panel.html"; }
}
