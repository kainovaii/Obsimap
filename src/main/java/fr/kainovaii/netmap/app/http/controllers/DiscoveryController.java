package fr.kainovaii.netmap.app.http.controllers;

import com.obsidian.core.http.controller.BaseController;
import com.obsidian.core.http.controller.annotations.Controller;
import com.obsidian.core.routing.methods.GET;
import com.obsidian.core.routing.methods.POST;
import com.obsidian.core.security.csrf.annotations.CsrfProtect;
import com.obsidian.core.security.user.RequireLogin;
import fr.kainovaii.netmap.app.network.NetworkScanner;
import spark.Request;
import spark.Response;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Discovery. The scan starts from a plain form POST, not a LiveComponent action: a debounced live:model can still
 * hold a half-typed value when the form is submitted, which used to reject a perfectly valid network.
 * The ScanPanel component only reports progress and the hosts found.
 */
@Controller
@RequireLogin
public class DiscoveryController extends BaseController
{
    @GET(value = "/discovery", name = "netmap.discovery")
    private Object discovery(Request req, Response res)
    {
        String cidr = req.queryParams("cidr");
        if (cidr == null || cidr.isBlank()) cidr = NetworkScanner.defaultCidr();

        Map<String, Object> model = new LinkedHashMap<>();
        model.put("nav", "discovery");
        model.put("cidr", cidr);
        return render("discovery/index.html", model);
    }

    @POST("/discovery/scan")
    @CsrfProtect
    private Object scan(Request req, Response res)
    {
        String cidr = req.queryParams("cidr");
        cidr = cidr == null ? "" : cidr.trim();
        if (cidr.isEmpty()) cidr = NetworkScanner.defaultCidr();

        String back = "/discovery?cidr=" + URLEncoder.encode(cidr, StandardCharsets.UTF_8);
        String err = NetworkScanner.start(cidr);
        if (err != null) return redirectWithError(err + " — received: " + cidr, back).toString();

        res.redirect(back);
        return "";
    }
}
