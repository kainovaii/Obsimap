package fr.kainovaii.netmap.app.omada;

import com.obsidian.core.database.DB;
import fr.kainovaii.netmap.app.models.Device;
import fr.kainovaii.netmap.app.models.Link;
import fr.kainovaii.netmap.app.network.NetmapEnv;
import fr.kainovaii.netmap.app.repository.DeviceRepository;
import fr.kainovaii.netmap.app.repository.LinkRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public final class OmadaSync
{
    private static final Logger log = LoggerFactory.getLogger(OmadaSync.class);
    private static final DeviceRepository DEVICES = new DeviceRepository();
    private static final LinkRepository LINKS = new LinkRepository();
    private static final String NOTE = "auto: omada";

    private OmadaSync()
    {
    }

    /**
     * Merges a router snapshot into the devices/links tables; never renames or re-kinds a device the user already edited.
     */
    public static void apply(Topology topology)
    {
        DB.withConnection(() -> {
            run(topology);
            return null;
        });
    }

    /**
     * Creates the Internet and router nodes, then imports DHCP clients, reservations and VPN peers linked to the router.
     */
    private static void run(Topology t)
    {
        if (t.subnets().isEmpty()) return;
        boolean monitor = "1".equals(NetmapEnv.get("NETMAP_OMADA_MONITOR"));
        List<Device> all = DEVICES.findAll();
        List<Link> links = LINKS.findAll();

        Topology.Subnet lan = t.subnets().get(0);
        Device router = find(all, lan.mac(), lan.gateway());
        if (router == null) {
            router = DEVICES.create(NetmapEnv.get("NETMAP_OMADA_NAME").isEmpty() ? "ER605" : NetmapEnv.get("NETMAP_OMADA_NAME"), "router", lan.gateway(), mac(lan.mac()), NOTE, monitor, false);
            all.add(router);
            log.info("Omada sync: router created");
        }

        Device internet = all.stream().filter(d -> "internet".equals(d.getKind())).findFirst().orElse(null);
        if (internet == null && !t.wans().isEmpty()) {
            internet = DEVICES.create("Internet", "internet", "", "", NOTE, false, false);
            all.add(internet);
        }
        if (internet != null && !t.wans().isEmpty()) {
            Topology.Wan wan = t.wans().get(0);
            link(links, internet, router, "ethernet", wan.name() + " " + wan.ip());
        }

        for (Topology.Device d : t.devices()) {
            if (d.subnet() == null) continue;
            Device existing = find(all, d.mac(), d.ip());
            if (existing == null) {
                String name = d.name().isBlank() ? "device-" + d.mac().substring(9).replace(":", "").toLowerCase() : d.name();
                existing = DEVICES.create(name, "other", d.ip(), mac(d.mac()), NOTE + " dhcp", monitor, false);
                all.add(existing);
                log.info("Omada sync: new device {} {}", name, d.ip());
            } else if (d.source() != Topology.Source.RESERVATION && (!d.ip().equals(existing.getIp()) || existing.getMac().isEmpty())) {
                DEVICES.update(existing, existing.getName(), existing.getKind(), d.ip(), mac(d.mac()), existing.getNote(), existing.isMonitored(), existing.isPublic());
            }
            if (!hasLinks(links, existing)) {
                link(links, router, existing, "ethernet", "");
            }
        }

        for (Topology.Tunnel tunnel : t.tunnels()) {
            Device existing = find(all, "", tunnel.ip());
            if (existing == null) {
                existing = DEVICES.create(tunnel.name() + " " + tunnel.ip(), "pc", tunnel.ip(), "", NOTE + " vpn", false, false);
                all.add(existing);
            }
            if (!hasLinks(links, existing)) {
                link(links, router, existing, "vpn", tunnel.name());
            }
        }
    }

    /**
     * Finds a device by MAC first (case and separator insensitive), then by IP.
     */
    private static Device find(List<Device> all, String rawMac, String ip)
    {
        String m = mac(rawMac);
        if (!m.isEmpty()) {
            for (Device d : all) {
                if (m.equals(mac(d.getMac()))) return d;
            }
        }
        if (ip != null && !ip.isBlank()) {
            for (Device d : all) {
                if (ip.equals(d.getIp())) return d;
            }
        }
        return null;
    }

    /**
     * Creates a link unless the two devices are already connected.
     */
    private static void link(List<Link> links, Device a, Device b, String medium, String label)
    {
        for (Link l : links) {
            if ((l.a() == a.id() && l.b() == b.id()) || (l.a() == b.id() && l.b() == a.id())) return;
        }
        links.add(LINKS.create(a.id(), b.id(), medium, label));
    }

    /**
     * True when the device already has at least one link (the user may have placed it behind a switch).
     */
    private static boolean hasLinks(List<Link> links, Device d)
    {
        for (Link l : links) {
            if (l.a() == d.id() || l.b() == d.id()) return true;
        }
        return false;
    }

    /**
     * Normalizes a MAC to the app's stored form: lower-case, colon separated.
     */
    private static String mac(String raw)
    {
        return raw == null ? "" : raw.trim().toLowerCase().replace('-', ':');
    }
}