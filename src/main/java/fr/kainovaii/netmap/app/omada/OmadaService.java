package fr.kainovaii.netmap.app.omada;

import fr.kainovaii.netmap.app.network.NetmapEnv;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

public final class OmadaService
{
    private static final Logger log = LoggerFactory.getLogger(OmadaService.class);
    private static final AtomicReference<RouterMonitor> MONITOR = new AtomicReference<>();

    private OmadaService()
    {
    }

    /**
     * Idempotent: starts the single router monitor from .env (NETMAP_OMADA_*); does nothing when NETMAP_OMADA_URL is empty.
     */
    public static synchronized void start()
    {
        String url = NetmapEnv.get("NETMAP_OMADA_URL");
        if (url.isEmpty() || MONITOR.get() != null) return;
        try {
            boolean insecure = !"0".equals(NetmapEnv.get("NETMAP_OMADA_INSECURE"));
            OmadaGatewayClient client = new OmadaGatewayClient(url, NetmapEnv.get("NETMAP_OMADA_USER"), NetmapEnv.get("NETMAP_OMADA_PASS"), insecure ? OmadaGatewayClient.insecureContext() : null);
            RouterMonitor monitor = new RouterMonitor(client);
            monitor.onUpdate(OmadaSync::apply);
            MONITOR.set(monitor);
            monitor.start(Duration.ofSeconds(Math.max(10, NetmapEnv.getInt("NETMAP_OMADA_POLL_SECONDS", 30))));
            Runtime.getRuntime().addShutdownHook(new Thread(monitor::close));
            log.info("Omada monitor started on {}", url);
        } catch (Exception e) {
            log.error("Omada monitor not started: {}", e.getMessage());
        }
    }

    /**
     * Returns the running monitor, or null when Omada is not configured.
     */
    public static RouterMonitor monitor()
    {
        return MONITOR.get();
    }
}
