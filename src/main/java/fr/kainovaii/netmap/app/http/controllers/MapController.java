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
public class MapController extends BaseController
{
    @GET(value = "/", name = "netmap.home")
    private Object home(Request req, Response res)
    {
        return render("map/index.html", Map.of());
    }
}
