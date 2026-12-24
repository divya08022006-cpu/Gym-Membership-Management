import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class BackendApp {

    private static final Path MEMBERS_FILE = Paths.get("memberships_data.json");
    private static final Path REVIEWS_FILE = Paths.get("reviews_data.json");

    private static final List<MembershipRequest> REQUESTS =
            Collections.synchronizedList(new ArrayList<>());
    private static final List<ReviewItem> REVIEWS =
            Collections.synchronizedList(new ArrayList<>());

    static class MembershipRequest {
        final int id;
        final String name;
        final String phone;
        final String plan;
        final String batch;
        final String createdAt;

        MembershipRequest(int id, String name, String phone, String plan, String batch, String createdAt) {
            this.id = id;
            this.name = name;
            this.phone = phone;
            this.plan = plan;
            this.batch = batch;
            this.createdAt = createdAt;
        }
    }

    static class ReviewItem {
        final int id;
        final String name;
        final String rating;
        final String review;
        final String createdAt;

        ReviewItem(int id, String name, String rating, String review, String createdAt) {
            this.id = id;
            this.name = name;
            this.rating = rating;
            this.review = review;
            this.createdAt = createdAt;
        }
    }

    public static void main(String[] args) throws IOException {
        loadMemberships();
        loadReviews();

        HttpServer server = HttpServer.create(new InetSocketAddress(8082), 0);

        server.createContext("/api/plans", BackendApp::handlePlans);
        server.createContext("/api/memberships", BackendApp::handleMemberships);
        server.createContext("/api/reviews", BackendApp::handleReviews);

        server.setExecutor(null);
        System.out.println("Gym backend running at http://localhost:8082");
        server.start();
    }

    private static void handlePlans(HttpExchange exchange) throws IOException {
        addCorsHeaders(exchange);
        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            return;
        }
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }

        String json = "["
                + "{\"id\":1,\"name\":\"Starter Monthly\",\"price\":\"Rs. 1,200 / mo\",\"batch\":\"Morning & Evening\",\"perks\":\"Cardio + Strength floor access\"},"
                + "{\"id\":2,\"name\":\"Pro Quarterly\",\"price\":\"Rs. 3,100 / 3 mo\",\"batch\":\"Flexible\",\"perks\":\"Full gym + Group HIIT + Diet chart\"},"
                + "{\"id\":3,\"name\":\"PT Annual\",\"price\":\"Rs. 11,500 / yr\",\"batch\":\"Priority Slot\",\"perks\":\"1-on-1 Trainer + Body assessment + Sauna\"}"
                + "]";
        sendJson(exchange, 200, json);
    }

    private static void handleMemberships(HttpExchange exchange) throws IOException {
        addCorsHeaders(exchange);
        String method = exchange.getRequestMethod();

        if ("OPTIONS".equalsIgnoreCase(method)) {
            exchange.sendResponseHeaders(204, -1);
            return;
        }

        if ("GET".equalsIgnoreCase(method)) {
            sendJson(exchange, 200, membershipsToJson());
            return;
        }

        if ("POST".equalsIgnoreCase(method)) {
            String body = readRequestBody(exchange.getRequestBody());
            String name = extractJsonField(body, "name").trim();
            String phone = extractJsonField(body, "phone").trim();
            String plan = extractJsonField(body, "plan").trim();
            String batch = extractJsonField(body, "batch").trim();

            if (name.isEmpty() || phone.isEmpty() || plan.isEmpty() || batch.isEmpty()) {
                sendJson(exchange, 400, "{\"error\":\"Name, phone, plan, batch ellam required.\"}");
                return;
            }

            MembershipRequest saved;
            synchronized (REQUESTS) {
                int nextId = REQUESTS.isEmpty() ? 1 : REQUESTS.get(REQUESTS.size() - 1).id + 1;
                saved = new MembershipRequest(nextId, name, phone, plan, batch, Instant.now().toString());
                REQUESTS.add(saved);
                saveMembershipsLocked();
            }

            String res = "{\"id\":" + saved.id
                    + ",\"message\":\"Welcome " + escapeJson(saved.name) + "! "
                    + escapeJson(saved.plan) + " request save aagiruchu.\"}";
            sendJson(exchange, 201, res);
            return;
        }

        if ("DELETE".equalsIgnoreCase(method)) {
            int id = parseIdFromPath(exchange.getRequestURI().getPath());
            boolean removed;
            synchronized (REQUESTS) {
                removed = REQUESTS.removeIf(r -> r.id == id);
                if (removed) {
                    saveMembershipsLocked();
                }
            }
            sendJson(exchange, removed ? 200 : 404,
                    removed ? "{\"message\":\"Deleted\"}" : "{\"error\":\"Not found\"}");
            return;
        }

        sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
    }

    private static void handleReviews(HttpExchange exchange) throws IOException {
        addCorsHeaders(exchange);
        String method = exchange.getRequestMethod();

        if ("OPTIONS".equalsIgnoreCase(method)) {
            exchange.sendResponseHeaders(204, -1);
            return;
        }

        if ("GET".equalsIgnoreCase(method)) {
            sendJson(exchange, 200, reviewsToJson());
            return;
        }

        if ("POST".equalsIgnoreCase(method)) {
            String body = readRequestBody(exchange.getRequestBody());
            String name = extractJsonField(body, "name").trim();
            String rating = extractJsonField(body, "rating").trim();
            String review = extractJsonField(body, "review").trim();

            if (name.isEmpty() || review.isEmpty()) {
                sendJson(exchange, 400, "{\"error\":\"Name and review required.\"}");
                return;
            }

            ReviewItem saved;
            synchronized (REVIEWS) {
                int nextId = REVIEWS.isEmpty() ? 1 : REVIEWS.get(REVIEWS.size() - 1).id + 1;
                saved = new ReviewItem(
                        nextId,
                        name,
                        rating.isEmpty() ? "5" : rating,
                        review,
                        Instant.now().toString()
                );
                REVIEWS.add(saved);
                saveReviewsLocked();
            }

            sendJson(exchange, 201, "{\"id\":" + saved.id + ",\"message\":\"Review saved.\"}");
            return;
        }

        if ("DELETE".equalsIgnoreCase(method)) {
            int id = parseIdFromPath(exchange.getRequestURI().getPath());
            boolean removed;
            synchronized (REVIEWS) {
                removed = REVIEWS.removeIf(r -> r.id == id);
                if (removed) {
                    saveReviewsLocked();
                }
            }
            sendJson(exchange, removed ? 200 : 404,
                    removed ? "{\"message\":\"Deleted\"}" : "{\"error\":\"Not found\"}");
            return;
        }

        sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
    }

    private static int parseIdFromPath(String path) {
        String raw = URLDecoder.decode(path.substring(path.lastIndexOf('/') + 1), StandardCharsets.UTF_8);
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String membershipsToJson() {
        StringBuilder sb = new StringBuilder("[");
        synchronized (REQUESTS) {
            for (int i = 0; i < REQUESTS.size(); i++) {
                MembershipRequest r = REQUESTS.get(i);
                if (i > 0) sb.append(",");
                sb.append("{\"id\":").append(r.id)
                  .append(",\"name\":\"").append(escapeJson(r.name)).append("\"")
                  .append(",\"phone\":\"").append(escapeJson(r.phone)).append("\"")
                  .append(",\"plan\":\"").append(escapeJson(r.plan)).append("\"")
                  .append(",\"batch\":\"").append(escapeJson(r.batch)).append("\"")
                  .append(",\"createdAt\":\"").append(escapeJson(r.createdAt)).append("\"}");
            }
        }
        return sb.append("]").toString();
    }

    private static String reviewsToJson() {
        StringBuilder sb = new StringBuilder("[");
        synchronized (REVIEWS) {
            for (int i = 0; i < REVIEWS.size(); i++) {
                ReviewItem r = REVIEWS.get(i);
                if (i > 0) sb.append(",");
                sb.append("{\"id\":").append(r.id)
                  .append(",\"name\":\"").append(escapeJson(r.name)).append("\"")
                  .append(",\"rating\":\"").append(escapeJson(r.rating)).append("\"")
                  .append(",\"review\":\"").append(escapeJson(r.review)).append("\"")
                  .append(",\"createdAt\":\"").append(escapeJson(r.createdAt)).append("\"}");
            }
        }
        return sb.append("]").toString();
    }

    private static void loadMemberships() {
        if (!Files.exists(MEMBERS_FILE)) return;
        try {
            String json = Files.readString(MEMBERS_FILE, StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("\\{[^\\{\\}]*\\}").matcher(json);
            synchronized (REQUESTS) {
                REQUESTS.clear();
                while (m.find()) {
                    String obj = m.group();
                    int id = parseIntField(obj, "id");
                    String name = extractJsonField(obj, "name");
                    if (id > 0 && !name.isEmpty()) {
                        REQUESTS.add(new MembershipRequest(
                                id, name,
                                extractJsonField(obj, "phone"),
                                extractJsonField(obj, "plan"),
                                extractJsonField(obj, "batch"),
                                extractJsonField(obj, "createdAt")
                        ));
                    }
                }
            }
        } catch (IOException ignored) {
        }
    }

    private static void loadReviews() {
        if (!Files.exists(REVIEWS_FILE)) return;
        try {
            String json = Files.readString(REVIEWS_FILE, StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("\\{[^\\{\\}]*\\}").matcher(json);
            synchronized (REVIEWS) {
                REVIEWS.clear();
                while (m.find()) {
                    String obj = m.group();
                    int id = parseIntField(obj, "id");
                    String name = extractJsonField(obj, "name");
                    if (id > 0 && !name.isEmpty()) {
                        REVIEWS.add(new ReviewItem(
                                id, name,
                                extractJsonField(obj, "rating"),
                                extractJsonField(obj, "review"),
                                extractJsonField(obj, "createdAt")
                        ));
                    }
                }
            }
        } catch (IOException ignored) {
        }
    }

    private static void saveMembershipsLocked() {
        try {
            Files.writeString(MEMBERS_FILE, membershipsToJson(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private static void saveReviewsLocked() {
        try {
            Files.writeString(REVIEWS_FILE, reviewsToJson(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private static int parseIntField(String json, String field) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*(\\d+)").matcher(json);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    private static void addCorsHeaders(HttpExchange exchange) {
        Headers h = exchange.getResponseHeaders();
        h.set("Access-Control-Allow-Origin", "*");
        h.set("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
        h.set("Access-Control-Allow-Headers", "Content-Type");
    }

    private static String readRequestBody(InputStream in) throws IOException {
        return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }

    private static String extractJsonField(String json, String field) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"");
        Matcher m = p.matcher(json);
        if (!m.find()) return "";
        return m.group(1).replace("\\\"", "\"").replace("\\\\", "\\");
    }

    private static String escapeJson(String v) {
        if (v == null) return "";
        return v.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static void sendJson(HttpExchange exchange, int code, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
