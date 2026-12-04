package fr.kainovaii.netmap.app.http.controllers;

import com.obsidian.core.http.controller.BaseController;
import com.obsidian.core.http.controller.annotations.Controller;
import com.obsidian.core.routing.methods.GET;
import com.obsidian.core.security.user.RequireLogin;
import fr.kainovaii.netmap.app.network.Monitor;
import fr.kainovaii.netmap.app.omada.OmadaService;
import spark.Request;
import spark.Response;

import java.util.Map;

@Controller
public class MapController extends BaseController
{
    /** Controllers are created at boot: the background monitors start with the app, not with the first visitor. */
    public MapController()
    {
        Monitor.start();
        OmadaService.start();
    }

    @GET(value = "/", name = "netmap.home")
    @RequireLogin
    private Object home(Request req, Response res)
    {
        return render("map/index.html", Map.of());
    }
}
