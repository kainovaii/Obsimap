package fr.kainovaii.netmap.app.omada;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;
import java.io.IOException;
import java.math.BigInteger;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Arrays;

public class OmadaGatewayClient implements AutoCloseable
{
    private static final Logger log = LoggerFactory.getLogger(OmadaGatewayClient.class);

    private final String base;
    private final HttpClient http;
    private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
    private final ObjectMapper mapper = new ObjectMapper();
    private final String username;
    private final String password;
    private String stok;

    /**
     * Creates a client for a standalone Omada gateway; base is the exact URL used in the browser (e.g. https://cerbere.kainovaii.dev).
     */
    public OmadaGatewayClient(String base, String username, String password, SSLContext ssl)
    {
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("Omada password missing");
        }
        this.base = base.replaceAll("/+$", "");
        this.username = username;
        this.password = password;
        HttpClient.Builder builder = HttpClient.newBuilder()
            .cookieHandler(cookies)
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER);
        if (ssl != null) {
            builder.sslContext(ssl);
        }
        this.http = builder.build();
    }

    /**
     * Logs in like the web UI does: login page, uptime, RSA key, then encrypted credentials. Never retries on failure.
     */
    public synchronized void login() throws IOException, InterruptedException
    {
        close();
        stok = "";
        cookies.getCookieStore().removeAll();
        page("/webpages/login.html");
        String uptime = raw("locale", "lang", "operation=read").path("result").path("uptime").asText("");
        JsonNode key = data("login", "login", mapper.createObjectNode().put("method", "get")).path("result").path("password");
        if (uptime.isEmpty() || !key.isArray() || key.size() < 2) {
            throw new IOException("Unexpected login handshake: uptime='" + uptime + "' key=" + key);
        }
        BigInteger n = new BigInteger(key.get(0).asText(), 16);
        BigInteger e = new BigInteger(key.get(1).asText(), 16);
        log.debug("Omada handshake uptime={} keyBits={} exponent={} cookies={}", uptime, n.bitLength(), e, cookies.getCookieStore().getCookies().size());
        ObjectNode payload = mapper.createObjectNode().put("method", "login");
        payload.putObject("params").put("username", username).put("password", encrypt(password + "_" + uptime, n, e));
        JsonNode answer = data("login", "login", payload);
        check(answer, "login?form=login");
        stok = answer.path("result").path("stok").asText();
        log.info("Omada login ok on {}", base);
    }

    /**
     * Reads a record or list, logging in first if needed.
     */
    public JsonNode get(String path, String form) throws IOException, InterruptedException
    {
        return authed(path, form, mapper.createObjectNode().put("method", "get")).path("result");
    }

    /**
     * Writes a full record; read it with get() first, modify, then pass it back whole.
     */
    public JsonNode set(String path, String form, JsonNode record) throws IOException, InterruptedException
    {
        ObjectNode payload = mapper.createObjectNode().put("method", "set");
        payload.set("params", record);
        return authed(path, form, payload);
    }

    /**
     * Appends an entry to a list endpoint at the given index.
     */
    public JsonNode add(String path, String form, int index, JsonNode fields) throws IOException, InterruptedException
    {
        ObjectNode payload = mapper.createObjectNode().put("method", "add");
        ObjectNode params = payload.putObject("params").put("index", index).put("old", "add").put("id", "add");
        params.set("new", fields);
        return authed(path, form, payload);
    }

    /**
     * Deletes a list entry.
     */
    public JsonNode delete(String path, String form, String key, int index, String extraKey) throws IOException, InterruptedException
    {
        ObjectNode payload = mapper.createObjectNode().put("method", "delete");
        payload.putObject("params").put("key", key).put("index", String.valueOf(index)).put("extraKey", extraKey);
        return authed(path, form, payload);
    }

    /**
     * Ends the session; the gateway only allows one admin session at a time.
     */
    @Override
    public synchronized void close()
    {
        if (stok == null || stok.isEmpty()) {
            return;
        }
        try {
            data("login", "logout", mapper.createObjectNode().put("method", "logout"));
        } catch (Exception ignored) {
        }
        stok = null;
    }

    /**
     * Runs an authenticated call, logging in lazily and re-logging once if the session expired.
     */
    private synchronized JsonNode authed(String path, String form, JsonNode payload) throws IOException, InterruptedException
    {
        if (stok == null || stok.isEmpty()) {
            login();
        }
        JsonNode answer = data(path, form, payload);
        if (sessionExpired(answer)) {
            log.info("Omada session expired, logging in again");
            login();
            answer = data(path, form, payload);
        }
        if (answer.isMissingNode()) {
            throw new OmadaException("empty", path + "?form=" + form, "endpoint returned no JSON (unsupported on this firmware or needs params)");
        }
        check(answer, path + "?form=" + form);
        return answer;
    }

    /**
     * True only when the gateway explicitly rejects the session (HTTP 401/403 or a session error code).
     */
    private boolean sessionExpired(JsonNode answer)
    {
        String code = answer.path("error_code").asText("0");
        return code.equals("401") || code.equals("403") || code.equals("-40401");
    }

    /**
     * Throws an OmadaException when error_code is not zero.
     */
    private void check(JsonNode answer, String endpoint) throws OmadaException
    {
        String code = answer.path("error_code").asText("0");
        if (!"0".equals(code)) {
            throw new OmadaException(code, endpoint, answer.toString());
        }
    }

    /**
     * Posts data=JSON like the web UI.
     */
    private JsonNode data(String path, String form, JsonNode payload) throws IOException, InterruptedException
    {
        return raw(path, form, "data=" + URLEncoder.encode(mapper.writeValueAsString(payload), StandardCharsets.UTF_8));
    }

    /**
     * Posts a raw form body to the LuCI endpoint with browser-like headers.
     */
    private JsonNode raw(String path, String form, String body) throws IOException, InterruptedException
    {
        String token = stok == null ? "" : stok;
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/cgi-bin/luci/;stok=" + token + "/" + path + "?form=" + form))
            .timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Origin", base)
            .header("Referer", base + "/webpages/login.html")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        log.debug("Omada {}?form={} status={} body={}", path, form, response.statusCode(), mask(response.body()));
        if (response.statusCode() == 401 || response.statusCode() == 403) {
            return mapper.createObjectNode().put("error_code", String.valueOf(response.statusCode()));
        }
        if (response.statusCode() != 200 || response.body().isBlank() || response.body().trim().startsWith("<")) {
            return mapper.missingNode();
        }
        return mapper.readTree(response.body());
    }

    /**
     * Loads a page so the gateway can set its session cookie, as a browser would.
     */
    private void page(String path) throws IOException, InterruptedException
    {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(10)).GET().build();
        HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
        log.debug("Omada GET {} status={}", path, response.statusCode());
    }

    /**
     * Hides the session token in debug logs.
     */
    private static String mask(String body)
    {
        return body.replaceAll("(\"stok\"\\s*:\\s*\")[^\"]+", "$1***");
    }

    /**
     * Textbook RSA without PKCS#1 padding: zero right-padded block raised to e mod n, as lowercase hex.
     */
    private static String encrypt(String secret, BigInteger n, BigInteger e)
    {
        byte[] block = Arrays.copyOf(secret.getBytes(StandardCharsets.UTF_8), (n.bitLength() + 7) / 8);
        String hex = new BigInteger(1, block).modPow(e, n).toString(16);
        return hex.length() % 2 == 1 ? "0" + hex : hex;
    }

    /**
     * SSL context that accepts a self-signed certificate without hostname check; only for direct LAN access by IP.
     */
    public static SSLContext insecureContext() throws Exception
    {
        TrustManager[] trustAll = { new X509ExtendedTrustManager()
        {
            public void checkClientTrusted(X509Certificate[] chain, String auth) {}
            public void checkServerTrusted(X509Certificate[] chain, String auth) {}
            public void checkClientTrusted(X509Certificate[] chain, String auth, Socket socket) {}
            public void checkServerTrusted(X509Certificate[] chain, String auth, Socket socket) {}
            public void checkClientTrusted(X509Certificate[] chain, String auth, SSLEngine engine) {}
            public void checkServerTrusted(X509Certificate[] chain, String auth, SSLEngine engine) {}
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        } };
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, trustAll, new SecureRandom());
        return context;
    }

    public static class OmadaException extends IOException
    {
        private final String code;

        /**
         * Wraps a gateway error code (700 bad credentials, 15102 partial record, 15101 bad params...).
         */
        public OmadaException(String code, String endpoint, String body)
        {
            super("Omada error " + code + " on " + endpoint + " -> " + mask(body));
            this.code = code;
        }

        /**
         * Returns the raw gateway error code.
         */
        public String code()
        {
            return code;
        }
    }
}
