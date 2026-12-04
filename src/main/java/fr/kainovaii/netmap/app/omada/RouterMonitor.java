package fr.kainovaii.netmap.app.omada;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public class RouterMonitor implements AutoCloseable
{
    private static final Logger log = LoggerFactory.getLogger(RouterMonitor.class);

    private final OmadaGatewayClient client;
    private final AtomicReference<Topology> current = new AtomicReference<>(Topology.empty());
    private final AtomicReference<String> lastError = new AtomicReference<>();
    private volatile Consumer<Topology> listener = t -> {};
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().factory());

    /**
     * Builds the monitor around a single shared gateway client.
     */
    public RouterMonitor(OmadaGatewayClient client)
    {
        this.client = client;
    }

    /**
     * Registers a callback run after every successful poll (e.g. syncing into the database).
     */
    public void onUpdate(Consumer<Topology> listener)
    {
        this.listener = listener;
    }

    /**
     * Starts background polling; call once at application boot.
     */
    public void start(Duration interval)
    {
        scheduler.scheduleWithFixedDelay(this::refresh, 0, interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Returns the latest topology snapshot; never touches the router.
     */
    public Topology current()
    {
        return current.get();
    }

    /**
     * Returns the last polling error, or null when the last poll succeeded.
     */
    public String lastError()
    {
        return lastError.get();
    }

    /**
     * Returns the time of the last successful poll.
     */
    public Instant lastUpdate()
    {
        return current.get().at();
    }

    /**
     * Polls the gateway and swaps the snapshot; a failing optional endpoint degrades to empty data.
     */
    private void refresh()
    {
        try {
            JsonNode status = client.get("admin/interface", "status2");
            Topology topology = TopologyMapper.map(
                status,
                optional("admin/dhcps", "client"),
                optional("admin/dhcps", "reservation"),
                optional("admin/routing", "system_routetbl"),
                optional("admin/switch", "state"));
            current.set(topology);
            lastError.set(null);
            try {
                listener.accept(topology);
            } catch (Exception e) {
                log.warn("Omada listener failed: {}", e.toString());
            }
        } catch (OmadaGatewayClient.OmadaException e) {
            lastError.set(e.getMessage());
            log.warn("Omada poll failed: {}", e.getMessage());
            if ("700".equals(e.code())) {
                log.error("Omada credentials rejected, stopping monitor to avoid lockout");
                scheduler.shutdown();
            }
        } catch (Exception e) {
            lastError.set(e.getMessage());
            log.warn("Omada poll failed: {}", e.toString());
            if (e.getCause() instanceof OmadaGatewayClient.OmadaException oe && "700".equals(oe.code())) {
                log.error("Omada credentials rejected, stopping monitor to avoid lockout");
                scheduler.shutdown();
            }
        }
    }

    /**
     * Reads an endpoint, returning a missing node instead of failing the whole poll.
     */
    private JsonNode optional(String path, String form)
    {
        try {
            return client.get(path, form);
        } catch (OmadaGatewayClient.OmadaException e) {
            if ("700".equals(e.code())) throw new IllegalStateException(e);
            log.debug("Omada {}?form={} skipped: {}", path, form, e.getMessage());
            return MissingNode.getInstance();
        } catch (Exception e) {
            log.debug("Omada {}?form={} skipped: {}", path, form, e.toString());
            return MissingNode.getInstance();
        }
    }

    /**
     * Stops polling and logs out.
     */
    @Override
    public void close()
    {
        scheduler.shutdownNow();
        client.close();
    }
}
