package fr.kainovaii.netmap.app.http.controllers;

import com.obsidian.core.http.controller.BaseController;
import com.obsidian.core.http.controller.annotations.Controller;
import com.obsidian.core.routing.methods.GET;
import com.obsidian.core.security.user.RequireLogin;
import spark.Request;
import spark.Response;

import java.util.Map;

@Controller
@RequireLogin
public class DiscoveryController extends BaseController
{
    @GET(value = "/discovery", name = "netmap.discovery")
    private Object discovery(Request req, Response res)
    {
        return render("discovery/index.html", Map.of("nav", "discovery"));
    }
}
