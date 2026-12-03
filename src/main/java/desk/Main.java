package desk;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Executors;
import static java.nio.charset.StandardCharsets.UTF_8;

public class Main {
    public static void main(String[] args) throws Exception {
        Path data = Path.of(System.getenv().getOrDefault("DATA_DIR","data"));
        Files.createDirectories(data);
        Ledger ledger = new Ledger(data.resolve("ledger.db").toString());
        Path web = Path.of(System.getenv().getOrDefault("WEB_DIR","frontend/dist")).toAbsolutePath().normalize();
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT","8080"));
        var server = HttpServer.create(new InetSocketAddress(System.getenv().getOrDefault("HOST","127.0.0.1"),port),32);
        server.createContext("/", x -> {
            try {
                String path = x.getRequestURI().getPath();
                String method = x.getRequestMethod();
                if (path.equals("/api/state") && method.equals("GET")) {
                    json(x,200,ledger.snapshot());
                } else if (path.equals("/api/commands") && method.equals("POST")) {
                    if (!"desk-ui".equals(x.getRequestHeaders().getFirst("X-Client"))) throw new Ledger.Problem(400,"Missing client header");
                    var bytes = x.getRequestBody().readNBytes(8193);
                    if (bytes.length>8192) throw new Ledger.Problem(413,"Command too large");
                    var fields = new HashMap<String,String>();
                    for (var pair : new String(bytes,UTF_8).split("&")) {
                        var kv = pair.split("=",2);
                        if (kv.length!=2) throw new Ledger.Problem(400,"Malformed command");
                        fields.put(URLDecoder.decode(kv[0],UTF_8), URLDecoder.decode(kv[1],UTF_8));
                    }
                    json(x,200,Map.of("id",ledger.command(fields)));
                } else {
                    Path asset = web.resolve(path.equals("/") ? "index.html" : path.substring(1)).normalize();
                    if (!method.equals("GET") || !asset.startsWith(web) || !Files.isRegularFile(asset)) throw new Ledger.Problem(404,"Not found");
                    String mime = asset.toString().endsWith(".js") ? "text/javascript" : asset.toString().endsWith(".css") ? "text/css" : "text/html";
                    send(x,200,mime,Files.readAllBytes(asset));
                }
            } catch (Ledger.Problem e) { json(x,e.status,Map.of("error",e.getMessage())); }
            catch (IllegalArgumentException e) { json(x,400,Map.of("error","Invalid command encoding")); }
            catch (Exception e) { json(x,500,Map.of("error","Command could not be completed")); }
            finally { x.close(); }
        });
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();
        System.out.println("Funding Desk listening on port " + port);
    }
    static void json(HttpExchange x,int status,Object body) throws IOException {
        send(x,status,"application/json",Json.encode(body).getBytes(UTF_8));
    }
    static void send(HttpExchange x,int status,String mime,byte[] bytes) throws IOException {
        x.getResponseHeaders().set("Content-Type",mime+"; charset=utf-8");
        x.getResponseHeaders().set("X-Content-Type-Options","nosniff");
        x.sendResponseHeaders(status,bytes.length);
        x.getResponseBody().write(bytes);
    }
}
