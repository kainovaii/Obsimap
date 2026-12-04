package fr.kainovaii.netmap.app.omada;

import java.time.Instant;
import java.util.List;

public record Topology(List<Wan> wans, List<Subnet> subnets, List<Device> devices, List<Port> ports, List<Tunnel> tunnels, Instant at)
{
    public record Wan(String name, String ip, String gateway, String proto, boolean up) {}

    public record Subnet(String name, String iface, String cidr, String gateway, String mac, boolean up) {}

    public record Device(String mac, String ip, String name, String subnet, Source source, String lease, boolean online) {}

    public record Port(int number, boolean up, String speed, String duplex) {}

    public record Tunnel(String name, String ip) {}

    public enum Source { DHCP, RESERVATION, DHCP_RESERVED }

    /**
     * Returns an empty topology used before the first poll.
     */
    public static Topology empty()
    {
        return new Topology(List.of(), List.of(), List.of(), List.of(), List.of(), Instant.EPOCH);
    }

    /**
     * Returns the devices attached to the given subnet name.
     */
    public List<Device> devicesIn(String subnet)
    {
        return devices.stream().filter(d -> subnet.equals(d.subnet())).toList();
    }

    /**
     * Returns devices whose IP matches no known subnet (stale reservations, etc.).
     */
    public List<Device> orphans()
    {
        return devices.stream().filter(d -> d.subnet() == null).toList();
    }
}
