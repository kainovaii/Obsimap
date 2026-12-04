package fr.kainovaii.netmap.app.http.controllers;

import com.obsidian.core.http.controller.BaseController;
import com.obsidian.core.http.controller.annotations.Controller;
import com.obsidian.core.routing.methods.GET;
import spark.Request;
import spark.Response;

import java.util.Map;

/** Public status page: no @RequireLogin, anyone can see the devices marked public. */
@Controller
public class StatusController extends BaseController
{
    @GET(value = "/status", name = "netmap.status")
    private Object status(Request req, Response res)
    {
        return render("status/index.html", Map.of());
    }
}
