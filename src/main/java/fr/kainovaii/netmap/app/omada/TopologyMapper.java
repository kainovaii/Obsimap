package fr.kainovaii.netmap.app.omada;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class TopologyMapper
{
    private TopologyMapper()
    {
    }

    /**
     * Builds a topology from the raw results of interface/status2, dhcps/client, dhcps/reservation, routing/system_routetbl and switch/state.
     */
    public static Topology map(JsonNode status, JsonNode clients, JsonNode reservations, JsonNode routes, JsonNode ports)
    {
        List<Topology.Wan> wans = new ArrayList<>();
        List<Topology.Subnet> subnets = new ArrayList<>();
        for (JsonNode i : status.path("normal")) {
            String name = i.path("t_name").asText();
            boolean up = i.path("t_isup").asBoolean(false);
            if (name.startsWith("WAN")) {
                wans.add(new Topology.Wan(i.path("t_label").asText(name), i.path("ipaddr").asText(), i.path("gateway").asText(), i.path("t_proto").asText(), up));
            } else {
                String ip = i.path("ipaddr").asText();
                subnets.add(new Topology.Subnet(i.path("t_label").asText(name), name, cidr(ip, i.path("netmask").asText()), ip, mac(i.path("macaddr").asText("")), up));
            }
        }

        Map<String, Topology.Device> devices = new LinkedHashMap<>();
        for (JsonNode c : clients) {
            String mac = mac(c.path("macaddr").asText());
            String ip = c.path("ipaddr").asText();
            devices.put(mac, new Topology.Device(mac, ip, c.path("name").asText(""), subnetOf(ip, subnets), Topology.Source.DHCP, c.path("leasetime").asText(""), true));
        }
        for (JsonNode r : reservations) {
            if (!"on".equals(r.path("enable").asText())) continue;
            String mac = mac(r.path("mac").asText());
            String note = r.path("note").asText("");
            Topology.Device known = devices.get(mac);
            if (known != null) {
                String name = known.name().isBlank() ? note : known.name();
                devices.put(mac, new Topology.Device(mac, known.ip(), name, known.subnet(), Topology.Source.DHCP_RESERVED, known.lease(), true));
            } else {
                String ip = r.path("ip").asText();
                devices.put(mac, new Topology.Device(mac, ip, note, subnetOf(ip, subnets), Topology.Source.RESERVATION, "", false));
            }
        }

        Set<String> known = wans.stream().map(Topology.Wan::name).collect(Collectors.toCollection(HashSet::new));
        subnets.forEach(s -> {
            known.add(s.name());
            known.add(s.iface());
        });
        List<Topology.Tunnel> tunnels = new ArrayList<>();
        for (JsonNode r : routes) {
            String iface = r.path("interface").asText();
            if (!known.contains(iface) && !iface.startsWith("WAN") && "255.255.255.255".equals(r.path("mask").asText())) {
                tunnels.add(new Topology.Tunnel(r.path("t_label").asText(iface), r.path("dest").asText()));
            }
        }

        List<Topology.Port> portList = new ArrayList<>();
        for (JsonNode p : ports) {
            portList.add(new Topology.Port(p.path("port").asInt(), "connected".equals(p.path("state").asText()), p.path("speed").asText(), p.path("duplex").asText()));
        }

        return new Topology(wans, subnets, List.copyOf(devices.values()), portList, tunnels, Instant.now());
    }

    /**
     * Normalizes a MAC to upper-case colon form.
     */
    static String mac(String raw)
    {
        return raw.trim().toUpperCase().replace('-', ':');
    }

    /**
     * Returns the network CIDR for an address and dotted mask, e.g. 192.168.20.1 + 255.255.255.0 -> 192.168.20.0/24.
     */
    static String cidr(String ip, String mask)
    {
        if (ip.isBlank() || mask.isBlank()) return "";
        long m = toLong(mask);
        return fromLong(toLong(ip) & m) + "/" + Long.bitCount(m);
    }

    /**
     * Returns the name of the subnet containing the IP, or null.
     */
    static String subnetOf(String ip, List<Topology.Subnet> subnets)
    {
        if (ip.isBlank()) return null;
        long addr = toLong(ip);
        for (Topology.Subnet s : subnets) {
            if (s.cidr().isBlank()) continue;
            String[] parts = s.cidr().split("/");
            int bits = Integer.parseInt(parts[1]);
            long mask = bits == 0 ? 0 : (0xFFFFFFFFL << (32 - bits)) & 0xFFFFFFFFL;
            if ((addr & mask) == toLong(parts[0])) return s.name();
        }
        return null;
    }

    /**
     * Converts a dotted IPv4 to an unsigned long.
     */
    private static long toLong(String ip)
    {
        long value = 0;
        for (String octet : ip.split("\\.")) {
            value = (value << 8) | Integer.parseInt(octet);
        }
        return value;
    }

    /**
     * Converts an unsigned long to dotted IPv4.
     */
    private static String fromLong(long v)
    {
        return ((v >> 24) & 255) + "." + ((v >> 16) & 255) + "." + ((v >> 8) & 255) + "." + (v & 255);
    }
}
