package fr.kainovaii.netmap.app.network;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Layered layout computed on the server (no JavaScript): the roots (Internet, else router/firewall, else the best
 * connected device) are on the top row, every other device sits one row below its closest parent, and the order inside
 * a row follows the average position of the parents to limit crossings. Devices with no link at all go on a last row.
 * The result is plain maps for the Pebble template (SVG).
 */
public final class TopologyLayout
{
    public record Dev(long id, String name, String kind, String ip, String status) {}
    public record Lnk(long id, long a, long b, String medium, String label) {}

    public static final int NODE_W = 176, NODE_H = 58, GAP_X = 36, GAP_Y = 90, PAD = 40, MIN_W = 640;

    private TopologyLayout() {}

    public static Map<String, Object> compute(List<Dev> devs, List<Lnk> links, long selected)
    {
        Map<Long, Dev> byId = new LinkedHashMap<>();
        for (Dev d : devs) byId.put(d.id(), d);

        Map<Long, List<Long>> adj = new HashMap<>();
        List<Lnk> valid = new ArrayList<>();
        for (Lnk l : links)
        {
            if (!byId.containsKey(l.a()) || !byId.containsKey(l.b()) || l.a() == l.b()) continue;
            valid.add(l);
            adj.computeIfAbsent(l.a(), k -> new ArrayList<>()).add(l.b());
            adj.computeIfAbsent(l.b(), k -> new ArrayList<>()).add(l.a());
        }

        // ── layers ──
        Map<Long, Integer> layer = new HashMap<>();
        Deque<Long> queue = new ArrayDeque<>();
        for (long root : roots(devs, adj))
        {
            layer.put(root, 0);
            queue.add(root);
        }
        while (!queue.isEmpty())
        {
            long cur = queue.poll();
            for (long nxt : adj.getOrDefault(cur, List.of()))
            {
                if (layer.containsKey(nxt)) continue;
                layer.put(nxt, layer.get(cur) + 1);
                queue.add(nxt);
            }
        }

        // devices not reached from a root: linked groups below the tree, isolated devices on the very last row
        int depth = layer.values().stream().mapToInt(i -> i).max().orElse(-1);
        for (Dev d : devs)
        {
            if (layer.containsKey(d.id()) || !adj.containsKey(d.id())) continue;
            int base = depth + 1;
            layer.put(d.id(), base);
            queue.add(d.id());
            while (!queue.isEmpty())
            {
                long cur = queue.poll();
                for (long nxt : adj.getOrDefault(cur, List.of()))
                {
                    if (layer.containsKey(nxt)) continue;
                    layer.put(nxt, layer.get(cur) + 1);
                    queue.add(nxt);
                }
            }
            depth = layer.values().stream().mapToInt(i -> i).max().orElse(depth);
        }
        int lone = depth + 1;
        boolean hasLone = false;
        for (Dev d : devs)
        {
            if (!layer.containsKey(d.id())) { layer.put(d.id(), lone); hasLone = true; }
        }
        int layers = hasLone ? lone + 1 : depth + 1;

        // ── order inside each row ──
        List<List<Dev>> rows = new ArrayList<>();
        for (int i = 0; i < layers; i++) rows.add(new ArrayList<>());
        for (Dev d : devs) rows.get(layer.get(d.id())).add(d);

        Comparator<Dev> base = Comparator
                .comparingInt((Dev d) -> DeviceKind.of(d.kind()).rank)
                .thenComparing(Dev::name, String.CASE_INSENSITIVE_ORDER);
        Map<Long, Integer> pos = new HashMap<>();
        for (int i = 0; i < rows.size(); i++)
        {
            List<Dev> row = rows.get(i);
            if (i == 0 || (hasLone && i == layers - 1))
            {
                row.sort(base);
            }
            else
            {
                Map<Long, Double> bary = new HashMap<>();
                for (Dev d : row)
                {
                    double sum = 0;
                    int n = 0;
                    for (long nb : adj.getOrDefault(d.id(), List.of()))
                    {
                        if (layer.get(nb) == i - 1 && pos.containsKey(nb)) { sum += pos.get(nb); n++; }
                    }
                    bary.put(d.id(), n == 0 ? 1e6 : sum / n);
                }
                row.sort(Comparator.comparingDouble((Dev d) -> bary.get(d.id())).thenComparing(base));
            }
            for (int j = 0; j < row.size(); j++) pos.put(row.get(j).id(), j);
        }

        // ── coordinates ──
        int widest = 1;
        for (List<Dev> r : rows) widest = Math.max(widest, r.size());
        int width = Math.max(MIN_W, PAD * 2 + widest * NODE_W + (widest - 1) * GAP_X);
        int height = Math.max(240, PAD * 2 + Math.max(1, layers) * NODE_H + Math.max(0, layers - 1) * GAP_Y + 40);

        Map<Long, int[]> xy = new HashMap<>();
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++)
        {
            List<Dev> row = rows.get(i);
            int rowW = row.size() * NODE_W + Math.max(0, row.size() - 1) * GAP_X;
            int x0 = (width - rowW) / 2;
            int y = PAD + i * (NODE_H + GAP_Y);
            for (int j = 0; j < row.size(); j++)
            {
                Dev d = row.get(j);
                int x = x0 + j * (NODE_W + GAP_X);
                xy.put(d.id(), new int[]{x, y, i});

                Map<String, Object> n = new LinkedHashMap<>();
                n.put("id", String.valueOf(d.id()));
                n.put("x", x);
                n.put("y", y);
                n.put("w", NODE_W);
                n.put("h", NODE_H);
                n.put("name", cut(d.name(), 16));
                n.put("ip", cut(d.ip(), 18));
                n.put("badge", DeviceKind.of(d.kind()).badge);
                n.put("status", d.status());
                n.put("selected", d.id() == selected);
                n.put("tx", x + 50);
                n.put("bx", x + 8);
                n.put("by", y + 8);
                n.put("dotx", x + NODE_W - 12);
                n.put("doty", y + 12);
                nodes.add(n);
            }
        }

        // ── links ──
        List<Map<String, Object>> edges = new ArrayList<>();
        for (Lnk l : valid)
        {
            int[] a = xy.get(l.a()), b = xy.get(l.b());
            if (a == null || b == null) continue;
            if (a[2] > b[2] || (a[2] == b[2] && a[0] > b[0])) { int[] t = a; a = b; b = t; }

            String path;
            int mx, my;
            if (a[2] == b[2])
            {
                int x1 = a[0] + NODE_W / 2, x2 = b[0] + NODE_W / 2, yb = a[1] + NODE_H;
                path = "M" + x1 + " " + yb + " Q" + ((x1 + x2) / 2) + " " + (yb + 44) + " " + x2 + " " + yb;
                mx = (x1 + x2) / 2;
                my = yb + 24;
            }
            else
            {
                int x1 = a[0] + NODE_W / 2, y1 = a[1] + NODE_H, x2 = b[0] + NODE_W / 2, y2 = b[1];
                int ym = (y1 + y2) / 2;
                path = "M" + x1 + " " + y1 + " C" + x1 + " " + ym + " " + x2 + " " + ym + " " + x2 + " " + y2;
                mx = (x1 + x2) / 2;
                my = ym;
            }

            String medium = l.medium() == null ? "ethernet" : l.medium();
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("d", path);
            e.put("dash", switch (medium) { case "wifi" -> "7 5"; case "vpn" -> "2 5"; case "virtual" -> "1 4"; default -> ""; });
            e.put("color", switch (medium) { case "wifi" -> "#38bdf8"; case "vpn" -> "#a78bfa"; case "virtual" -> "#52525b"; default -> "#71717a"; });
            e.put("hot", l.a() == selected || l.b() == selected);
            e.put("label", cut(l.label() == null ? "" : l.label(), 18));
            e.put("hasLabel", l.label() != null && !l.label().isBlank());
            e.put("mx", mx);
            e.put("my", my);
            edges.add(e);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("width", width);
        out.put("height", height);
        out.put("nodes", nodes);
        out.put("edges", edges);
        out.put("empty", devs.isEmpty());
        return out;
    }

    /** Internet devices, else routers/firewalls, else the most connected device. */
    private static List<Long> roots(List<Dev> devs, Map<Long, List<Long>> adj)
    {
        for (String kind : new String[]{"internet", "firewall", "router"})
        {
            List<Long> found = new ArrayList<>();
            for (Dev d : devs) if (kind.equals(d.kind()) && adj.containsKey(d.id())) found.add(d.id());
            if (!found.isEmpty())
            {
                if (kind.equals("internet")) return found;
                // several gateways: only the top one(s), the others hang below if linked to it
                found.sort(Comparator.comparingInt(id -> -adj.get(id).size()));
                return List.of(found.get(0));
            }
        }
        Long best = null;
        for (Dev d : devs)
        {
            if (!adj.containsKey(d.id())) continue;
            if (best == null || adj.get(d.id()).size() > adj.get(best).size()) best = d.id();
        }
        return best == null ? List.of() : List.of(best);
    }

    private static String cut(String s, int max)
    {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
