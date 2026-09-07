package gg.vape.profileapi;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

public final class ProfileApiServer {
    private static final int PORT = Integer.getInteger(
            "vape.profileApi.port", 8080).intValue();
    private static final String VERSION = "local-profile-api-v2";
    private static final Path DATA_DIRECTORY = Paths.get(System.getProperty(
            "vape.profileApi.dataDirectory",
            Paths.get(System.getProperty("user.home"), ".vape", "api-data")
                    .toString()));
    private static final Gson GSON = new GsonBuilder()
            .serializeNulls()
            .setPrettyPrinting()
            .create();
    private static final Object STORAGE_LOCK = new Object();
    private static JsonObject usersByToken = new JsonObject();
    private static JsonObject profilesByToken = new JsonObject();
    private static JsonObject settingsByToken = new JsonObject();
    private static HttpServer server;

    private ProfileApiServer() {
    }

    public static void main(String[] args) throws Exception {
        start();
        new CountDownLatch(1).await();
    }

    public static synchronized void start() throws IOException {
        if (server != null) {
            return;
        }

        Files.createDirectories(DATA_DIRECTORY);
        synchronized (STORAGE_LOCK) {
            usersByToken = readObject("users-v2.json");
            profilesByToken = readObject("profiles-v2.json");
            settingsByToken = readObject("settings-v2.json");
        }

        HttpServer newServer = HttpServer.create(
                new InetSocketAddress("127.0.0.1", PORT), 0);
        newServer.createContext("/health", ProfileApiServer::handleHealth);
        newServer.createContext("/api/v1/", ProfileApiServer::handleApiRequest);
        newServer.setExecutor(Executors.newCachedThreadPool(
                new DaemonThreadFactory()));
        newServer.start();
        server = newServer;
        log("Started " + VERSION + " on http://127.0.0.1:" + PORT);
    }

    private static void handleHealth(HttpExchange exchange) throws IOException {
        JsonObject data = new JsonObject();
        data.addProperty("version", VERSION);
        sendSuccess(exchange, data);
    }

    private static void handleApiRequest(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getPath();
            String[] parts = path.split("/");
            if (parts.length < 4 || !"api".equals(parts[1])
                    || !"v1".equals(parts[2])) {
                sendFailure(exchange, "Invalid API path");
                return;
            }
            String token = parts[3];

            if (path.endsWith("/authenticated")) {
                handleAccountInfo(exchange);
            } else if (path.contains("/profile/private/save/user/")) {
                handleSaveUserData(exchange, token);
            } else if (path.contains("/profile/private/save/profile/")) {
                handleSaveProfileData(exchange, token);
            } else if (path.endsWith("/profile/private/all")) {
                handleGetUserData(exchange, token);
            } else if (path.contains("/profile/private/reserve/")) {
                sendSuccess(exchange, uuidPrimitive());
            } else if (path.contains("/settings/save/")) {
                handleSaveSettings(exchange, token, routeTail(path, "/settings/save/"));
            } else if (path.contains("/settings/load/")) {
                handleLoadSettings(exchange, token, routeTail(path, "/settings/load/"));
            } else if (path.endsWith("/profile/public/tags")) {
                sendSuccess(exchange, new JsonArray());
            } else if (path.endsWith("/profile/public/list")) {
                sendSuccess(exchange, emptyPage());
            } else {
                sendFailure(exchange, "Endpoint is unavailable in the local API");
            }
        } catch (Throwable error) {
            log("Request failed: " + error.getClass().getName() + ": "
                    + String.valueOf(error.getMessage()));
            sendFailure(exchange, "Local API request failed");
        }
    }

    private static void handleAccountInfo(HttpExchange exchange) throws IOException {
        JsonObject account = new JsonObject();
        account.addProperty("userId", 1L);
        account.addProperty("username", "Local");
        account.addProperty("accountCreation", "2020-01-01T00:00:00.000Z");
        account.addProperty("licensed", true);
        account.addProperty("registered", true);
        account.addProperty("profiles", true);
        account.addProperty("banned", false);
        sendSuccess(exchange, account);
    }

    private static void handleSaveUserData(HttpExchange exchange, String token)
            throws IOException {
        JsonObject payload = readJsonBody(exchange);
        synchronized (STORAGE_LOCK) {
            usersByToken.add(token, copyObject(payload));
            persist("users-v2.json", usersByToken);
        }
        sendSuccess(exchange, booleanPrimitive(true));
    }

    private static void handleSaveProfileData(HttpExchange exchange, String token)
            throws IOException {
        JsonObject payload = readJsonBody(exchange);
        JsonObject savedProfiles = new JsonObject();

        synchronized (STORAGE_LOCK) {
            JsonObject storedProfiles = getOrCreateObject(profilesByToken, token);
            JsonArray updatedProfiles = getArray(payload, "updatedProfiles");
            for (JsonElement element : updatedProfiles) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject remoteProfile = copyObject(element.getAsJsonObject());
                String localId = getString(remoteProfile, "uuid");
                String profileId = validUuid(getString(remoteProfile, "profileId"));
                if (profileId == null) {
                    profileId = findProfileIdByLocalId(storedProfiles, localId);
                }
                if (profileId == null) {
                    profileId = UUID.randomUUID().toString();
                }

                remoteProfile.addProperty("profileId", profileId);
                if (validUuid(localId) == null) {
                    remoteProfile.addProperty("uuid", profileId);
                }
                if (!remoteProfile.has("name") || remoteProfile.get("name").isJsonNull()) {
                    remoteProfile.addProperty("name", "Profile");
                }
                if (!remoteProfile.has("vapeVersion")
                        || remoteProfile.get("vapeVersion").isJsonNull()) {
                    remoteProfile.addProperty("vapeVersion", "4.21");
                }
                if (!remoteProfile.has("data") || !remoteProfile.get("data").isJsonObject()) {
                    remoteProfile.add("data", new JsonObject());
                }
                if (!remoteProfile.has("metadata")) {
                    remoteProfile.add("metadata", JsonNull.INSTANCE);
                }

                storedProfiles.add(profileId, copyObject(remoteProfile));
                savedProfiles.add(profileId, remoteProfile);
            }

            JsonArray deletedProfiles = getArray(payload, "deletedProfiles");
            for (JsonElement element : deletedProfiles) {
                if (element.isJsonPrimitive()) {
                    storedProfiles.remove(element.getAsString());
                }
            }
            profilesByToken.add(token, storedProfiles);
            persist("profiles-v2.json", profilesByToken);
        }

        sendSuccess(exchange, savedProfiles);
    }

    private static void handleGetUserData(HttpExchange exchange, String token)
            throws IOException {
        JsonObject response = new JsonObject();
        synchronized (STORAGE_LOCK) {
            JsonObject user = getObject(usersByToken, token);
            response.add("friends", copyOrDefault(user, "friends", new JsonArray()));
            response.add("otherData", copyOrDefault(user, "otherData", new JsonArray()));
            JsonObject profiles = getObject(profilesByToken, token);
            response.add("profiles", profiles == null
                    ? new JsonObject() : copyObject(profiles));
        }
        response.add("publicProfiles", new JsonObject());
        sendSuccess(exchange, response);
    }

    private static void handleSaveSettings(HttpExchange exchange, String token,
            String scope) throws IOException {
        JsonObject payload = readJsonBody(exchange);
        synchronized (STORAGE_LOCK) {
            JsonObject tokenSettings = getOrCreateObject(settingsByToken, token);
            tokenSettings.add(scope, copyObject(payload));
            settingsByToken.add(token, tokenSettings);
            persist("settings-v2.json", settingsByToken);
        }
        sendSuccess(exchange, booleanPrimitive(true));
    }

    private static void handleLoadSettings(HttpExchange exchange, String token,
            String scope) throws IOException {
        JsonObject result = null;
        synchronized (STORAGE_LOCK) {
            JsonObject tokenSettings = getObject(settingsByToken, token);
            if (tokenSettings != null && tokenSettings.has(scope)
                    && tokenSettings.get(scope).isJsonObject()) {
                result = copyObject(tokenSettings.getAsJsonObject(scope));
            }
        }
        if (result == null) {
            sendFailure(exchange, "No saved settings for scope " + scope);
            return;
        }
        sendSuccess(exchange, result);
    }

    private static JsonObject readJsonBody(HttpExchange exchange) throws IOException {
        StringBuilder body = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                exchange.getRequestBody(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                body.append(line);
            }
        }
        if (body.length() == 0) {
            return new JsonObject();
        }
        JsonElement parsed = new JsonParser().parse(body.toString());
        if (!parsed.isJsonObject()) {
            throw new IOException("Expected a JSON object request body");
        }
        return parsed.getAsJsonObject();
    }

    private static JsonObject readObject(String fileName) {
        Path path = DATA_DIRECTORY.resolve(fileName);
        if (!Files.isRegularFile(path)) {
            return new JsonObject();
        }
        try (BufferedReader reader = Files.newBufferedReader(
                path, StandardCharsets.UTF_8)) {
            JsonElement parsed = new JsonParser().parse(reader);
            return parsed != null && parsed.isJsonObject()
                    ? parsed.getAsJsonObject() : new JsonObject();
        } catch (Throwable error) {
            log("Ignoring invalid " + fileName + ": " + error.getMessage());
            return new JsonObject();
        }
    }

    private static void persist(String fileName, JsonObject value) throws IOException {
        Path target = DATA_DIRECTORY.resolve(fileName);
        Path temporary = DATA_DIRECTORY.resolve(fileName + ".tmp");
        try (BufferedWriter writer = Files.newBufferedWriter(
                temporary, StandardCharsets.UTF_8)) {
            GSON.toJson(value, writer);
        }
        try {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException unsupportedAtomicMove) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static JsonObject getOrCreateObject(JsonObject parent, String name) {
        JsonObject existing = getObject(parent, name);
        return existing == null ? new JsonObject() : existing;
    }

    private static JsonObject getObject(JsonObject parent, String name) {
        JsonElement element = parent.get(name);
        return element != null && element.isJsonObject()
                ? element.getAsJsonObject() : null;
    }

    private static JsonArray getArray(JsonObject parent, String name) {
        JsonElement element = parent.get(name);
        return element != null && element.isJsonArray()
                ? element.getAsJsonArray() : new JsonArray();
    }

    private static JsonElement copyOrDefault(JsonObject parent, String name,
            JsonElement fallback) {
        if (parent == null || !parent.has(name) || parent.get(name).isJsonNull()) {
            return fallback;
        }
        return copyElement(parent.get(name));
    }

    private static JsonObject copyObject(JsonObject value) {
        return copyElement(value).getAsJsonObject();
    }

    private static JsonElement copyElement(JsonElement value) {
        return new JsonParser().parse(GSON.toJson(value));
    }

    private static String getString(JsonObject object, String name) {
        JsonElement element = object.get(name);
        return element == null || element.isJsonNull() ? null : element.getAsString();
    }

    private static String validUuid(String value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value).toString();
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static String findProfileIdByLocalId(JsonObject profiles,
            String localId) {
        if (localId == null) {
            return null;
        }
        for (Map.Entry<String, JsonElement> entry : profiles.entrySet()) {
            if (entry.getValue().isJsonObject()
                    && localId.equals(getString(entry.getValue().getAsJsonObject(), "uuid"))) {
                return entry.getKey();
            }
        }
        return null;
    }

    private static String routeTail(String path, String marker) {
        String tail = path.substring(path.indexOf(marker) + marker.length());
        while (tail.endsWith("/")) {
            tail = tail.substring(0, tail.length() - 1);
        }
        return tail.toLowerCase(java.util.Locale.ROOT);
    }

    private static JsonObject emptyPage() {
        JsonObject page = new JsonObject();
        page.add("content", new JsonArray());
        page.addProperty("last", true);
        page.addProperty("totalPages", 0L);
        page.addProperty("totalElements", 0L);
        page.addProperty("size", 0L);
        page.addProperty("numberOfElements", 0L);
        return page;
    }

    private static JsonElement uuidPrimitive() {
        return new com.google.gson.JsonPrimitive(UUID.randomUUID().toString());
    }

    private static JsonElement booleanPrimitive(boolean value) {
        return new com.google.gson.JsonPrimitive(value);
    }

    private static void sendSuccess(HttpExchange exchange, JsonElement data)
            throws IOException {
        JsonObject response = new JsonObject();
        response.addProperty("successful", true);
        response.add("data", data);
        response.add("error", JsonNull.INSTANCE);
        sendJson(exchange, 200, response);
    }

    private static void sendFailure(HttpExchange exchange, String error)
            throws IOException {
        JsonObject response = new JsonObject();
        response.addProperty("successful", false);
        response.add("data", JsonNull.INSTANCE);
        response.addProperty("error", error);
        sendJson(exchange, 200, response);
    }

    private static void sendJson(HttpExchange exchange, int status,
            JsonObject response) throws IOException {
        byte[] bytes = GSON.toJson(response).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private static void log(String message) {
        try {
            Files.createDirectories(DATA_DIRECTORY);
            Path log = DATA_DIRECTORY.resolve("server.log");
            try (BufferedWriter writer = Files.newBufferedWriter(log,
                    StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND)) {
                writer.write(new java.util.Date() + " " + message);
                writer.newLine();
            }
        } catch (IOException ignored) {
        }
    }

    private static final class DaemonThreadFactory implements ThreadFactory {
        private final AtomicInteger counter = new AtomicInteger();

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable,
                    "Local-Profile-API-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }
}
