package gg.vape.profileapi;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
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
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ProfileApiServer {
    private static final String VERSION = "local-profile-api-v3";
    private static final String PUBLIC_FILE = "public-data-v1.json";
    private static final int PAGE_SIZE = 20;
    private static final Gson GSON = new GsonBuilder()
            .serializeNulls().setPrettyPrinting().create();
    private static final Object STORAGE_LOCK = new Object();
    private static final Pattern PUBLIC_ITEM = Pattern.compile(
            "^/profile/public/(\\d+)/(view|download|update|delete)$");
    private static final Pattern REVIEW_PAGE = Pattern.compile(
            "^/profile/public/review/view/(\\d+)/(\\d+)$");
    private static final Pattern REVIEW_ID = Pattern.compile(
            "^/profile/public/review/(respond|delete)/(\\d+)$");
    private static final Pattern RESPONSE_ID = Pattern.compile(
            "^/profile/public/review/delete/response/(\\d+)$");
    private static final Pattern REPORT_ID = Pattern.compile(
            "^/profile/public/reports/create/(review|response)/(\\d+)$");
    private static JsonObject usersByToken = new JsonObject();
    private static JsonObject profilesByToken = new JsonObject();
    private static JsonObject settingsByToken = new JsonObject();
    private static JsonObject publicData = new JsonObject();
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
        Path dataDirectory = dataDirectory();
        Files.createDirectories(dataDirectory);
        synchronized (STORAGE_LOCK) {
            usersByToken = readObject("users-v2.json");
            profilesByToken = readObject("profiles-v2.json");
            settingsByToken = readObject("settings-v2.json");
            publicData = readObject(PUBLIC_FILE);
            initializePublicData();
        }
        int port = Integer.getInteger("vape.profileApi.port", 8080).intValue();
        HttpServer newServer = HttpServer.create(
                new InetSocketAddress("127.0.0.1", port), 0);
        newServer.createContext("/health", ProfileApiServer::handleHealth);
        newServer.createContext("/api/v1/", ProfileApiServer::handleApiRequest);
        newServer.setExecutor(Executors.newCachedThreadPool(new DaemonThreadFactory()));
        newServer.start();
        server = newServer;
        log("Started " + VERSION + " on http://127.0.0.1:" + getPort());
    }

    public static synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    public static synchronized int getPort() {
        return server == null ? -1 : server.getAddress().getPort();
    }

    private static Path dataDirectory() {
        return Paths.get(System.getProperty("vape.profileApi.dataDirectory",
                Paths.get(System.getProperty("user.home"), ".vape", "api-data").toString()));
    }

    private static void initializePublicData() {
        if (!publicData.has("nextProfileId")) {
            publicData.addProperty("nextProfileId", 1L);
        }
        if (!publicData.has("nextReviewId")) {
            publicData.addProperty("nextReviewId", 1L);
        }
        if (!publicData.has("nextResponseId")) {
            publicData.addProperty("nextResponseId", 1L);
        }
        if (getObject(publicData, "profiles") == null) {
            publicData.add("profiles", new JsonObject());
        }
        if (!publicData.has("reports") || !publicData.get("reports").isJsonArray()) {
            publicData.add("reports", new JsonArray());
        }
    }

    private static void handleHealth(HttpExchange exchange) throws IOException {
        if (!requireMethod(exchange, "GET")) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("version", VERSION);
        sendSuccess(exchange, data);
    }

    private static void handleApiRequest(HttpExchange exchange) throws IOException {
        try {
            String path = normalizePath(exchange.getRequestURI().getPath());
            String prefix = "/api/v1/";
            if (!path.startsWith(prefix)) {
                sendFailure(exchange, "Invalid API path");
                return;
            }
            String remaining = path.substring(prefix.length());
            int separator = remaining.indexOf('/');
            if (separator <= 0) {
                sendFailure(exchange, "Invalid API path");
                return;
            }
            String token = remaining.substring(0, separator);
            String route = remaining.substring(separator);
            dispatch(exchange, token, route);
        } catch (IllegalArgumentException error) {
            sendFailure(exchange, error.getMessage() == null ? "Invalid request" : error.getMessage());
        } catch (Throwable error) {
            log("Request failed: " + error.getClass().getName() + ": "
                    + String.valueOf(error.getMessage()));
            sendFailure(exchange, "Local API request failed");
        }
    }

    private static void dispatch(HttpExchange exchange, String token, String route)
            throws IOException {
        if ("/authenticated".equals(route)) {
            if (requireMethod(exchange, "GET")) handleAccountInfo(exchange);
            return;
        }
        if (route.matches("^/register/[^/]+$")) {
            if (requireMethod(exchange, "GET")) sendSuccess(exchange, booleanPrimitive(true));
            return;
        }
        if ("/profile/private/save/user".equals(route)) {
            if (requireMethod(exchange, "POST")) handleSaveUserData(exchange, token);
            return;
        }
        if ("/profile/private/save/profile".equals(route)) {
            if (requireMethod(exchange, "POST")) handleSaveProfileData(exchange, token);
            return;
        }
        if ("/profile/private/all".equals(route)) {
            if (requireMethod(exchange, "GET")) handleGetUserData(exchange, token);
            return;
        }
        if ("/profile/private/reserve".equals(route)) {
            if (requireMethod(exchange, "POST")) sendSuccess(exchange, uuidPrimitive());
            return;
        }
        if (route.startsWith("/settings/save/") && validSingleTail(route, "/settings/save/")) {
            if (requireMethod(exchange, "POST")) {
                handleSaveSettings(exchange, token, route.substring("/settings/save/".length()));
            }
            return;
        }
        if (route.startsWith("/settings/load/") && validSingleTail(route, "/settings/load/")) {
            if (requireMethod(exchange, "GET")) {
                handleLoadSettings(exchange, token, route.substring("/settings/load/".length()));
            }
            return;
        }
        if ("/profile/public/create".equals(route)) {
            if (requireMethod(exchange, "POST")) handleCreatePublicProfile(exchange, token);
            return;
        }
        if ("/profile/public/edit".equals(route)) {
            if (requireMethod(exchange, "POST")) handleEditPublicProfile(exchange, token);
            return;
        }
        if ("/profile/public/list".equals(route)) {
            if (requireMethod(exchange, "POST")) handleListPublicProfiles(exchange, token);
            return;
        }
        if ("/profile/public/tags".equals(route)) {
            if (requireMethod(exchange, "GET")) handlePublicTags(exchange);
            return;
        }
        if ("/profile/public/regenerate/sharecode".equals(route)) {
            if (requireMethod(exchange, "POST")) handleRegenerateShareCode(exchange, token);
            return;
        }
        if ("/profile/public/review/create".equals(route)) {
            if (requireMethod(exchange, "POST")) handleCreateReview(exchange, token);
            return;
        }
        if ("/profile/public/review/mark".equals(route)) {
            if (requireMethod(exchange, "POST")) handleMarkReviews(exchange, token, false);
            return;
        }
        if ("/profile/public/review/mark/all".equals(route)) {
            if (requireMethod(exchange, "POST")) handleMarkReviews(exchange, token, true);
            return;
        }

        Matcher matcher = PUBLIC_ITEM.matcher(route);
        if (matcher.matches()) {
            String operation = matcher.group(2);
            String method = "delete".equals(operation) ? "DELETE" : "GET";
            if (requireMethod(exchange, method)) {
                handlePublicItem(exchange, token, parseLong(matcher.group(1)), operation);
            }
            return;
        }
        matcher = REVIEW_PAGE.matcher(route);
        if (matcher.matches()) {
            if (requireMethod(exchange, "GET")) {
                handleReviewPage(exchange, token, parseLong(matcher.group(1)),
                        parseLong(matcher.group(2)));
            }
            return;
        }
        matcher = RESPONSE_ID.matcher(route);
        if (matcher.matches()) {
            if (requireMethod(exchange, "DELETE")) {
                handleDeleteResponse(exchange, token, parseLong(matcher.group(1)));
            }
            return;
        }
        matcher = REVIEW_ID.matcher(route);
        if (matcher.matches()) {
            String operation = matcher.group(1);
            if (requireMethod(exchange, "respond".equals(operation) ? "POST" : "DELETE")) {
                if ("respond".equals(operation)) {
                    handleRespondToReview(exchange, token, parseLong(matcher.group(2)));
                } else {
                    handleDeleteReview(exchange, token, parseLong(matcher.group(2)));
                }
            }
            return;
        }
        matcher = REPORT_ID.matcher(route);
        if (matcher.matches()) {
            if (requireMethod(exchange, "POST")) {
                handleReport(exchange, token, matcher.group(1), parseLong(matcher.group(2)));
            }
            return;
        }
        sendFailure(exchange, "Endpoint is unavailable in the local API");
    }

    private static boolean validSingleTail(String route, String prefix) {
        String tail = route.substring(prefix.length());
        return !tail.isEmpty() && tail.indexOf('/') < 0;
    }

    private static String normalizePath(String path) {
        while (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path;
    }

    private static boolean requireMethod(HttpExchange exchange, String expected)
            throws IOException {
        if (expected.equals(exchange.getRequestMethod())) {
            return true;
        }
        exchange.getResponseHeaders().set("Allow", expected);
        sendFailure(exchange, "Method not allowed; expected " + expected);
        return false;
    }

    private static void handleAccountInfo(HttpExchange exchange) throws IOException {
        JsonObject account = localUser();
        account.addProperty("accountCreation", "2020-01-01T00:00:00.000Z");
        account.addProperty("licensed", true);
        account.addProperty("registered", true);
        account.addProperty("profiles", true);
        account.addProperty("banned", false);
        sendSuccess(exchange, account);
    }

    private static JsonObject localUser() {
        JsonObject user = new JsonObject();
        user.addProperty("userId", 1L);
        user.addProperty("username", "Local");
        return user;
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
            for (JsonElement element : getArray(payload, "updatedProfiles")) {
                if (!element.isJsonObject()) continue;
                JsonObject remoteProfile = copyObject(element.getAsJsonObject());
                String localId = getString(remoteProfile, "uuid");
                String profileId = validUuid(getString(remoteProfile, "profileId"));
                if (profileId == null) profileId = findProfileIdByLocalId(storedProfiles, localId);
                if (profileId == null) profileId = UUID.randomUUID().toString();
                remoteProfile.addProperty("profileId", profileId);
                if (validUuid(localId) == null) remoteProfile.addProperty("uuid", profileId);
                putDefault(remoteProfile, "name", new JsonPrimitive("Profile"));
                putDefault(remoteProfile, "vapeVersion", new JsonPrimitive("4.21"));
                if (!remoteProfile.has("data") || !remoteProfile.get("data").isJsonObject()) {
                    remoteProfile.add("data", new JsonObject());
                }
                if (!remoteProfile.has("metadata")) remoteProfile.add("metadata", JsonNull.INSTANCE);
                storedProfiles.add(profileId, copyObject(remoteProfile));
                savedProfiles.add(profileId, remoteProfile);
            }
            for (JsonElement element : getArray(payload, "deletedProfiles")) {
                if (element.isJsonPrimitive()) storedProfiles.remove(element.getAsString());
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
            response.add("profiles", profiles == null ? new JsonObject() : copyObject(profiles));
            JsonObject owned = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : publicProfiles().entrySet()) {
                JsonObject profile = entry.getValue().getAsJsonObject();
                if (token.equals(getString(profile, "_ownerToken"))) {
                    owned.add(entry.getKey(), renderProfile(profile, token));
                }
            }
            response.add("publicProfiles", owned);
        }
        sendSuccess(exchange, response);
    }

    private static void handleSaveSettings(HttpExchange exchange, String token,
            String scope) throws IOException {
        JsonObject payload = readJsonBody(exchange);
        synchronized (STORAGE_LOCK) {
            JsonObject tokenSettings = getOrCreateObject(settingsByToken, token);
            tokenSettings.add(scope.toLowerCase(Locale.ROOT), copyObject(payload));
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
            JsonElement saved = tokenSettings == null ? null
                    : tokenSettings.get(scope.toLowerCase(Locale.ROOT));
            if (saved != null && saved.isJsonObject()) result = copyObject(saved.getAsJsonObject());
        }
        if (result == null) {
            sendFailure(exchange, "No saved settings for scope " + scope);
        } else {
            sendSuccess(exchange, result);
        }
    }

    private static void handleCreatePublicProfile(HttpExchange exchange, String token)
            throws IOException {
        JsonObject payload = readJsonBody(exchange);
        requireFields(payload, "name", "description", "tags", "profileData");
        JsonObject rendered;
        synchronized (STORAGE_LOCK) {
            long id = nextId("nextProfileId");
            JsonObject profile = new JsonObject();
            profile.addProperty("profileId", id);
            profile.addProperty("_ownerToken", token);
            profile.addProperty("name", getRequiredString(payload, "name"));
            profile.addProperty("description", getRequiredString(payload, "description"));
            profile.add("tags", copyArray(getArray(payload, "tags")));
            profile.add("data", copyObjectValue(payload, "profileData"));
            profile.addProperty("_vapeVersion", getStringOr(payload, "vapeVersion", "4.21"));
            profile.addProperty("_listed", getBoolean(payload, "listed", true));
            profile.addProperty("_anonymous", getBoolean(payload, "anonymous", false));
            profile.addProperty("_shareCodeFriendsOnly",
                    getBoolean(payload, "shareCodeFriendsOnly", false));
            profile.addProperty("_derivedFrom", validUuid(getString(payload, "derivedFrom")));
            profile.addProperty("_downloadUuid", UUID.randomUUID().toString());
            profile.addProperty("shareCode", createShareCode());
            profile.addProperty("version", 1L);
            profile.addProperty("likes", 0L);
            profile.addProperty("dislikes", 0L);
            profile.addProperty("downloads", 0L);
            profile.addProperty("creationDate", now());
            profile.add("updatedDate", JsonNull.INSTANCE);
            profile.add("reviews", new JsonArray());
            publicProfiles().add(Long.toString(id), profile);
            persistPublic();
            rendered = renderProfile(profile, token);
        }
        sendSuccess(exchange, rendered);
    }

    private static void handleEditPublicProfile(HttpExchange exchange, String token)
            throws IOException {
        JsonObject payload = readJsonBody(exchange);
        long id = getRequiredLong(payload, "profileId");
        JsonObject rendered;
        synchronized (STORAGE_LOCK) {
            JsonObject profile = findOwnedProfile(id, token);
            if (profile == null) {
                sendFailure(exchange, "Public profile not found");
                return;
            }
            copyNonNullString(payload, profile, "name", "name");
            copyNonNullString(payload, profile, "description", "description");
            copyNonNullString(payload, profile, "vapeVersion", "_vapeVersion");
            copyNonNullString(payload, profile, "derivedFrom", "_derivedFrom");
            copyNonNullBoolean(payload, profile, "listed", "_listed");
            copyNonNullBoolean(payload, profile, "anonymous", "_anonymous");
            copyNonNullBoolean(payload, profile, "shareCodeFriendsOnly",
                    "_shareCodeFriendsOnly");
            // The 4.21 partial-payload builder emits [] when tags were omitted.
            if (payload.has("tags") && payload.get("tags").isJsonArray()
                    && payload.getAsJsonArray("tags").size() > 0) {
                profile.add("tags", copyArray(payload.getAsJsonArray("tags")));
            }
            if (payload.has("profileData") && payload.get("profileData").isJsonObject()) {
                profile.add("data", copyObject(payload.getAsJsonObject("profileData")));
                profile.addProperty("version", getLong(profile, "version", 1L) + 1L);
            }
            profile.addProperty("updatedDate", now());
            persistPublic();
            rendered = renderProfile(profile, token);
        }
        sendSuccess(exchange, rendered);
    }

    private static void handlePublicItem(HttpExchange exchange, String token, long id,
            String operation) throws IOException {
        JsonElement result;
        synchronized (STORAGE_LOCK) {
            JsonObject profile = getObject(publicProfiles(), Long.toString(id));
            if (profile == null) {
                sendFailure(exchange, "Public profile not found");
                return;
            }
            if ("delete".equals(operation)) {
                if (!token.equals(getString(profile, "_ownerToken"))) {
                    sendFailure(exchange, "Public profile not found");
                    return;
                }
                publicProfiles().remove(Long.toString(id));
                persistPublic();
                result = booleanPrimitive(true);
            } else if ("download".equals(operation) || "update".equals(operation)) {
                if ("download".equals(operation)) {
                    profile.addProperty("downloads", getLong(profile, "downloads", 0L) + 1L);
                    persistPublic();
                }
                result = renderRemoteProfile(profile);
            } else {
                result = renderProfile(profile, token);
            }
        }
        sendSuccess(exchange, result);
    }

    private static JsonObject renderRemoteProfile(JsonObject profile) {
        JsonObject remote = new JsonObject();
        String uuid = getString(profile, "_downloadUuid");
        remote.addProperty("uuid", uuid);
        remote.addProperty("profileId", uuid);
        remote.addProperty("name", getStringOr(profile, "name", "Profile"));
        remote.addProperty("vapeVersion", getStringOr(profile, "_vapeVersion", "4.21"));
        remote.add("data", copyObjectValue(profile, "data"));
        JsonObject metadata = new JsonObject();
        metadata.addProperty("publicProfileId", getLong(profile, "profileId", 0L));
        metadata.addProperty("version", getLong(profile, "version", 1L));
        metadata.addProperty("publishedVersion", getLong(profile, "version", 1L));
        remote.add("metadata", metadata);
        return remote;
    }

    private static JsonObject renderProfile(JsonObject profile, String token) {
        JsonObject result = new JsonObject();
        copyField(profile, result, "profileId");
        if (getBoolean(profile, "_anonymous", false)) {
            result.add("owner", JsonNull.INSTANCE);
        } else {
            result.add("owner", localUser());
        }
        copyField(profile, result, "name");
        copyField(profile, result, "description");
        result.add("tags", copyArray(getArray(profile, "tags")));
        result.add("data", copyObjectValue(profile, "data"));
        copyField(profile, result, "shareCode");
        copyField(profile, result, "version");
        copyField(profile, result, "likes");
        copyField(profile, result, "dislikes");
        copyField(profile, result, "downloads");
        copyField(profile, result, "creationDate");
        copyField(profile, result, "updatedDate");
        JsonArray visibleReviews = new JsonArray();
        JsonElement viewerReview = JsonNull.INSTANCE;
        for (JsonElement element : getArray(profile, "reviews")) {
            JsonObject review = element.getAsJsonObject();
            if (token.equals(getString(review, "_token"))) {
                viewerReview = renderReview(review);
            } else {
                visibleReviews.add(renderReview(review));
            }
        }
        result.add("viewerReview", viewerReview);
        result.add("reviews", page(visibleReviews, 0L));
        if (token.equals(getString(profile, "_ownerToken"))) {
            result.add("metadata", shareInfo(profile));
        } else {
            result.add("metadata", JsonNull.INSTANCE);
        }
        return result;
    }

    private static JsonObject shareInfo(JsonObject profile) {
        JsonObject info = new JsonObject();
        info.addProperty("derivedFrom", getString(profile, "_derivedFrom"));
        long unread = 0L;
        for (JsonElement element : getArray(profile, "reviews")) {
            JsonObject review = element.getAsJsonObject();
            if (!getBoolean(review, "read", false)) unread++;
        }
        info.addProperty("unreadNotifications", unread);
        info.addProperty("shareCode", getString(profile, "shareCode"));
        info.addProperty("listedPublicly", getBoolean(profile, "_listed", true));
        info.addProperty("shareCodeFriendsOnly",
                getBoolean(profile, "_shareCodeFriendsOnly", false));
        info.addProperty("uploadAnonymously", getBoolean(profile, "_anonymous", false));
        return info;
    }

    private static void handleRegenerateShareCode(HttpExchange exchange, String token)
            throws IOException {
        JsonObject payload = readJsonBody(exchange);
        long id = getRequiredLong(payload, "profileId");
        JsonObject result;
        synchronized (STORAGE_LOCK) {
            JsonObject profile = findOwnedProfile(id, token);
            if (profile == null) {
                sendFailure(exchange, "Public profile not found");
                return;
            }
            profile.addProperty("shareCode", createShareCode());
            persistPublic();
            result = shareInfo(profile);
        }
        sendSuccess(exchange, result);
    }

    private static void handleListPublicProfiles(HttpExchange exchange, String token)
            throws IOException {
        JsonObject payload = readJsonBody(exchange);
        final String mode = getStringOr(payload, "mode", "newest").toLowerCase(Locale.ROOT);
        long pageNumber = Math.max(0L, getLong(payload, "page", 0L));
        String search = getString(payload, "search");
        String normalizedSearch = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        Set<String> requestedTags = new HashSet<String>();
        for (JsonElement element : getArray(payload, "tags")) {
            requestedTags.add(element.getAsString().toLowerCase(Locale.ROOT));
        }
        List<JsonObject> matches = new ArrayList<JsonObject>();
        synchronized (STORAGE_LOCK) {
            for (Map.Entry<String, JsonElement> entry : publicProfiles().entrySet()) {
                JsonObject profile = entry.getValue().getAsJsonObject();
                boolean shareCodeMatch = !normalizedSearch.isEmpty()
                        && normalizedSearch.equals(getStringOr(profile, "shareCode", "")
                                .toLowerCase(Locale.ROOT));
                if (!getBoolean(profile, "_listed", true) && !shareCodeMatch
                        && !token.equals(getString(profile, "_ownerToken"))) continue;
                String name = getStringOr(profile, "name", "").toLowerCase(Locale.ROOT);
                String description = getStringOr(profile, "description", "").toLowerCase(Locale.ROOT);
                if (!normalizedSearch.isEmpty() && !shareCodeMatch
                        && !name.contains(normalizedSearch) && !description.contains(normalizedSearch)) continue;
                Set<String> profileTags = new HashSet<String>();
                for (JsonElement tag : getArray(profile, "tags")) {
                    profileTags.add(tag.getAsString().toLowerCase(Locale.ROOT));
                }
                if (!profileTags.containsAll(requestedTags)) continue;
                matches.add(profile);
            }
            Collections.sort(matches, new Comparator<JsonObject>() {
                @Override
                public int compare(JsonObject left, JsonObject right) {
                    long leftValue;
                    long rightValue;
                    if ("downloaded".equals(mode)) {
                        leftValue = getLong(left, "downloads", 0L);
                        rightValue = getLong(right, "downloads", 0L);
                    } else if ("rated".equals(mode)) {
                        leftValue = getLong(left, "likes", 0L) - getLong(left, "dislikes", 0L);
                        rightValue = getLong(right, "likes", 0L) - getLong(right, "dislikes", 0L);
                    } else {
                        leftValue = getLong(left, "profileId", 0L);
                        rightValue = getLong(right, "profileId", 0L);
                    }
                    return Long.compare(rightValue, leftValue);
                }
            });
            JsonArray summaries = new JsonArray();
            for (JsonObject profile : matches) summaries.add(renderSummary(profile));
            sendSuccess(exchange, page(summaries, pageNumber));
        }
    }

    private static JsonObject renderSummary(JsonObject profile) {
        JsonObject result = new JsonObject();
        copyField(profile, result, "profileId");
        result.add("owner", getBoolean(profile, "_anonymous", false)
                ? JsonNull.INSTANCE : localUser());
        copyField(profile, result, "name");
        copyField(profile, result, "version");
        copyField(profile, result, "likes");
        copyField(profile, result, "dislikes");
        result.add("tags", copyArray(getArray(profile, "tags")));
        copyField(profile, result, "shareCode");
        return result;
    }

    private static void handlePublicTags(HttpExchange exchange) throws IOException {
        final java.util.HashMap<String, Integer> counts = new java.util.HashMap<String, Integer>();
        synchronized (STORAGE_LOCK) {
            for (Map.Entry<String, JsonElement> entry : publicProfiles().entrySet()) {
                JsonObject profile = entry.getValue().getAsJsonObject();
                if (!getBoolean(profile, "_listed", true)) continue;
                for (JsonElement element : getArray(profile, "tags")) {
                    String tag = element.getAsString();
                    Integer count = counts.get(tag);
                    counts.put(tag, Integer.valueOf(count == null ? 1 : count.intValue() + 1));
                }
            }
        }
        List<String> tags = new ArrayList<String>(counts.keySet());
        Collections.sort(tags, new Comparator<String>() {
            @Override
            public int compare(String left, String right) {
                int count = Integer.compare(counts.get(right).intValue(), counts.get(left).intValue());
                return count != 0 ? count : left.compareToIgnoreCase(right);
            }
        });
        JsonArray result = new JsonArray();
        for (String tag : tags) result.add(tag);
        sendSuccess(exchange, result);
    }

    private static void handleCreateReview(HttpExchange exchange, String token)
            throws IOException {
        JsonObject payload = readJsonBody(exchange);
        long profileId = getRequiredLong(payload, "profileId");
        boolean liked = getBoolean(payload, "liked", false);
        String message = getString(payload, "reason");
        if (message == null) message = "";
        JsonObject result;
        synchronized (STORAGE_LOCK) {
            JsonObject profile = getObject(publicProfiles(), Long.toString(profileId));
            if (profile == null) {
                sendFailure(exchange, "Public profile not found");
                return;
            }
            JsonObject review = findReviewByToken(profile, token);
            if (review == null) {
                review = new JsonObject();
                review.addProperty("commentId", nextId("nextReviewId"));
                review.addProperty("profileId", profileId);
                review.addProperty("createdDate", now());
                review.addProperty("version", 1L);
                review.add("response", JsonNull.INSTANCE);
                review.addProperty("_token", token);
                getArray(profile, "reviews").add(review);
            } else {
                decrementRating(profile, getBoolean(review, "liked", false));
                review.addProperty("version", getLong(review, "version", 1L) + 1L);
            }
            review.addProperty("updatedDate", now());
            review.add("commenter", localUser());
            review.addProperty("message", message);
            review.addProperty("liked", liked);
            review.addProperty("latest", true);
            review.addProperty("read", false);
            incrementRating(profile, liked);
            persistPublic();
            result = renderReview(review);
        }
        sendSuccess(exchange, result);
    }

    private static void handleReviewPage(HttpExchange exchange, String token,
            long profileId, long pageNumber) throws IOException {
        JsonObject result;
        synchronized (STORAGE_LOCK) {
            JsonObject profile = getObject(publicProfiles(), Long.toString(profileId));
            if (profile == null) {
                sendFailure(exchange, "Public profile not found");
                return;
            }
            JsonArray reviews = new JsonArray();
            for (JsonElement element : getArray(profile, "reviews")) {
                JsonObject review = element.getAsJsonObject();
                if (!token.equals(getString(review, "_token"))) reviews.add(renderReview(review));
            }
            result = page(reviews, pageNumber);
        }
        sendSuccess(exchange, result);
    }

    private static JsonObject renderReview(JsonObject review) {
        JsonObject result = new JsonObject();
        String[] fields = {"commentId", "profileId", "createdDate", "updatedDate",
                "commenter", "message", "liked", "version", "latest", "read", "response"};
        for (String field : fields) copyField(review, result, field);
        return result;
    }

    private static void handleDeleteReview(HttpExchange exchange, String token, long reviewId)
            throws IOException {
        synchronized (STORAGE_LOCK) {
            ReviewLocation location = findReview(reviewId);
            if (location == null || (!token.equals(getString(location.review, "_token"))
                    && !token.equals(getString(location.profile, "_ownerToken")))) {
                sendFailure(exchange, "Review not found");
                return;
            }
            decrementRating(location.profile, getBoolean(location.review, "liked", false));
            location.reviews.remove(location.index);
            persistPublic();
        }
        sendSuccess(exchange, booleanPrimitive(true));
    }

    private static void handleRespondToReview(HttpExchange exchange, String token, long reviewId)
            throws IOException {
        JsonObject payload = readJsonBody(exchange);
        String message = getRequiredString(payload, "message");
        JsonObject result;
        synchronized (STORAGE_LOCK) {
            ReviewLocation location = findReview(reviewId);
            if (location == null || !token.equals(getString(location.profile, "_ownerToken"))) {
                sendFailure(exchange, "Review not found");
                return;
            }
            JsonObject response = location.review.has("response")
                    && location.review.get("response").isJsonObject()
                    ? location.review.getAsJsonObject("response") : new JsonObject();
            if (!response.has("id")) {
                response.addProperty("id", nextId("nextResponseId"));
                response.addProperty("createdDate", now());
            }
            response.addProperty("updatedDate", now());
            response.addProperty("response", message);
            location.review.add("response", response);
            persistPublic();
            result = copyObject(response);
        }
        sendSuccess(exchange, result);
    }

    private static void handleDeleteResponse(HttpExchange exchange, String token, long responseId)
            throws IOException {
        synchronized (STORAGE_LOCK) {
            ReviewLocation location = findResponse(responseId);
            if (location == null || !token.equals(getString(location.profile, "_ownerToken"))) {
                sendFailure(exchange, "Review response not found");
                return;
            }
            location.review.add("response", JsonNull.INSTANCE);
            persistPublic();
        }
        sendSuccess(exchange, booleanPrimitive(true));
    }

    private static void handleMarkReviews(HttpExchange exchange, String token, boolean all)
            throws IOException {
        JsonObject payload = readJsonBody(exchange);
        long profileId = getRequiredLong(payload, "profileId");
        Set<Long> ids = new HashSet<Long>();
        for (JsonElement element : getArray(payload, "reviewIds")) ids.add(element.getAsLong());
        synchronized (STORAGE_LOCK) {
            JsonObject profile = findOwnedProfile(profileId, token);
            if (profile == null) {
                sendFailure(exchange, "Public profile not found");
                return;
            }
            for (JsonElement element : getArray(profile, "reviews")) {
                JsonObject review = element.getAsJsonObject();
                if (all || ids.contains(Long.valueOf(getLong(review, "commentId", -1L)))) {
                    review.addProperty("read", true);
                }
            }
            persistPublic();
        }
        sendSuccess(exchange, booleanPrimitive(true));
    }

    private static void handleReport(HttpExchange exchange, String token, String type, long id)
            throws IOException {
        JsonObject payload = readJsonBody(exchange);
        synchronized (STORAGE_LOCK) {
            JsonObject report = new JsonObject();
            report.addProperty("type", type);
            report.addProperty("id", id);
            report.addProperty("token", token);
            report.addProperty("reason", getStringOr(payload, "reason", ""));
            report.addProperty("createdDate", now());
            publicData.getAsJsonArray("reports").add(report);
            persistPublic();
        }
        sendSuccess(exchange, booleanPrimitive(true));
    }

    private static ReviewLocation findReview(long reviewId) {
        for (Map.Entry<String, JsonElement> profileEntry : publicProfiles().entrySet()) {
            JsonObject profile = profileEntry.getValue().getAsJsonObject();
            JsonArray reviews = getArray(profile, "reviews");
            for (int i = 0; i < reviews.size(); i++) {
                JsonObject review = reviews.get(i).getAsJsonObject();
                if (getLong(review, "commentId", -1L) == reviewId) {
                    return new ReviewLocation(profile, reviews, review, i);
                }
            }
        }
        return null;
    }

    private static ReviewLocation findResponse(long responseId) {
        for (Map.Entry<String, JsonElement> profileEntry : publicProfiles().entrySet()) {
            JsonObject profile = profileEntry.getValue().getAsJsonObject();
            JsonArray reviews = getArray(profile, "reviews");
            for (int i = 0; i < reviews.size(); i++) {
                JsonObject review = reviews.get(i).getAsJsonObject();
                JsonObject response = getObject(review, "response");
                if (response != null && getLong(response, "id", -1L) == responseId) {
                    return new ReviewLocation(profile, reviews, review, i);
                }
            }
        }
        return null;
    }

    private static JsonObject findReviewByToken(JsonObject profile, String token) {
        for (JsonElement element : getArray(profile, "reviews")) {
            JsonObject review = element.getAsJsonObject();
            if (token.equals(getString(review, "_token"))) return review;
        }
        return null;
    }

    private static void incrementRating(JsonObject profile, boolean liked) {
        String field = liked ? "likes" : "dislikes";
        profile.addProperty(field, getLong(profile, field, 0L) + 1L);
    }

    private static void decrementRating(JsonObject profile, boolean liked) {
        String field = liked ? "likes" : "dislikes";
        profile.addProperty(field, Math.max(0L, getLong(profile, field, 0L) - 1L));
    }

    private static JsonObject page(JsonArray all, long pageNumber) {
        int total = all.size();
        long safePage = Math.max(0L, pageNumber);
        long startLong = safePage * PAGE_SIZE;
        int start = startLong > total ? total : (int) startLong;
        int end = Math.min(total, start + PAGE_SIZE);
        JsonArray content = new JsonArray();
        for (int i = start; i < end; i++) content.add(copyElement(all.get(i)));
        long totalPages = total == 0 ? 0L : (total + PAGE_SIZE - 1L) / PAGE_SIZE;
        JsonObject page = new JsonObject();
        page.add("content", content);
        page.addProperty("last", totalPages == 0L || safePage >= totalPages - 1L);
        page.addProperty("totalPages", totalPages);
        page.addProperty("totalElements", total);
        page.addProperty("size", PAGE_SIZE);
        page.addProperty("numberOfElements", content.size());
        return page;
    }

    private static JsonObject publicProfiles() {
        return publicData.getAsJsonObject("profiles");
    }

    private static JsonObject findOwnedProfile(long id, String token) {
        JsonObject profile = getObject(publicProfiles(), Long.toString(id));
        return profile != null && token.equals(getString(profile, "_ownerToken")) ? profile : null;
    }

    private static long nextId(String field) {
        long value = getLong(publicData, field, 1L);
        publicData.addProperty(field, value + 1L);
        return value;
    }

    private static String createShareCode() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8)
                .toUpperCase(Locale.ROOT);
    }

    private static String now() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date());
    }

    private static JsonObject readJsonBody(HttpExchange exchange) throws IOException {
        StringBuilder body = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                exchange.getRequestBody(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) body.append(line);
        }
        if (body.length() == 0) return new JsonObject();
        JsonElement parsed = new JsonParser().parse(body.toString());
        if (!parsed.isJsonObject()) throw new IllegalArgumentException("Expected a JSON object request body");
        return parsed.getAsJsonObject();
    }

    private static JsonObject readObject(String fileName) {
        Path path = dataDirectory().resolve(fileName);
        if (!Files.isRegularFile(path)) return new JsonObject();
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            JsonElement parsed = new JsonParser().parse(reader);
            return parsed != null && parsed.isJsonObject()
                    ? parsed.getAsJsonObject() : new JsonObject();
        } catch (Throwable error) {
            log("Ignoring invalid " + fileName + ": " + error.getMessage());
            return new JsonObject();
        }
    }

    private static void persistPublic() throws IOException {
        persist(PUBLIC_FILE, publicData);
    }

    private static void persist(String fileName, JsonObject value) throws IOException {
        Path directory = dataDirectory();
        Files.createDirectories(directory);
        Path target = directory.resolve(fileName);
        Path temporary = directory.resolve(fileName + ".tmp");
        try (BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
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
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static JsonArray getArray(JsonObject parent, String name) {
        JsonElement element = parent.get(name);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }

    private static JsonArray copyArray(JsonArray value) {
        return copyElement(value).getAsJsonArray();
    }

    private static JsonElement copyOrDefault(JsonObject parent, String name,
            JsonElement fallback) {
        if (parent == null || !parent.has(name) || parent.get(name).isJsonNull()) return fallback;
        return copyElement(parent.get(name));
    }

    private static JsonObject copyObject(JsonObject value) {
        return copyElement(value).getAsJsonObject();
    }

    private static JsonObject copyObjectValue(JsonObject parent, String name) {
        JsonElement value = parent.get(name);
        return value != null && value.isJsonObject()
                ? copyObject(value.getAsJsonObject()) : new JsonObject();
    }

    private static JsonElement copyElement(JsonElement value) {
        return new JsonParser().parse(GSON.toJson(value));
    }

    private static void copyField(JsonObject source, JsonObject target, String name) {
        JsonElement value = source.get(name);
        target.add(name, value == null ? JsonNull.INSTANCE : copyElement(value));
    }

    private static void putDefault(JsonObject object, String name, JsonElement value) {
        if (!object.has(name) || object.get(name).isJsonNull()) object.add(name, value);
    }

    private static String getString(JsonObject object, String name) {
        JsonElement element = object.get(name);
        return element == null || element.isJsonNull() ? null : element.getAsString();
    }

    private static String getStringOr(JsonObject object, String name, String fallback) {
        String value = getString(object, name);
        return value == null ? fallback : value;
    }

    private static long getLong(JsonObject object, String name, long fallback) {
        JsonElement element = object.get(name);
        return element == null || element.isJsonNull() ? fallback : element.getAsLong();
    }

    private static boolean getBoolean(JsonObject object, String name, boolean fallback) {
        JsonElement element = object.get(name);
        return element == null || element.isJsonNull() ? fallback : element.getAsBoolean();
    }

    private static long getRequiredLong(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull()) throw new IllegalArgumentException("Missing field " + name);
        return element.getAsLong();
    }

    private static String getRequiredString(JsonObject object, String name) {
        String value = getString(object, name);
        if (value == null) throw new IllegalArgumentException("Missing field " + name);
        return value;
    }

    private static void requireFields(JsonObject object, String... names) {
        for (String name : names) {
            if (!object.has(name) || object.get(name).isJsonNull()) {
                throw new IllegalArgumentException("Missing field " + name);
            }
        }
    }

    private static void copyNonNullString(JsonObject source, JsonObject target,
            String sourceName, String targetName) {
        String value = getString(source, sourceName);
        if (value != null) target.addProperty(targetName, value);
    }

    private static void copyNonNullBoolean(JsonObject source, JsonObject target,
            String sourceName, String targetName) {
        JsonElement value = source.get(sourceName);
        if (value != null && !value.isJsonNull()) target.addProperty(targetName, value.getAsBoolean());
    }

    private static String validUuid(String value) {
        if (value == null) return null;
        try {
            return UUID.fromString(value).toString();
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static String findProfileIdByLocalId(JsonObject profiles, String localId) {
        if (localId == null) return null;
        for (Map.Entry<String, JsonElement> entry : profiles.entrySet()) {
            if (entry.getValue().isJsonObject()
                    && localId.equals(getString(entry.getValue().getAsJsonObject(), "uuid"))) {
                return entry.getKey();
            }
        }
        return null;
    }

    private static long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("Invalid numeric route parameter");
        }
    }

    private static JsonElement uuidPrimitive() {
        return new JsonPrimitive(UUID.randomUUID().toString());
    }

    private static JsonElement booleanPrimitive(boolean value) {
        return new JsonPrimitive(value);
    }

    private static void sendSuccess(HttpExchange exchange, JsonElement data)
            throws IOException {
        JsonObject response = new JsonObject();
        response.addProperty("successful", true);
        response.add("data", data == null ? JsonNull.INSTANCE : data);
        response.add("error", JsonNull.INSTANCE);
        sendJson(exchange, response);
    }

    private static void sendFailure(HttpExchange exchange, String error)
            throws IOException {
        JsonObject response = new JsonObject();
        response.addProperty("successful", false);
        response.add("data", JsonNull.INSTANCE);
        response.addProperty("error", error);
        sendJson(exchange, response);
    }

    private static void sendJson(HttpExchange exchange, JsonObject response) throws IOException {
        byte[] bytes = GSON.toJson(response).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private static void log(String message) {
        try {
            Path directory = dataDirectory();
            Files.createDirectories(directory);
            Path log = directory.resolve("server.log");
            try (BufferedWriter writer = Files.newBufferedWriter(log, StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND)) {
                writer.write(new Date() + " " + message);
                writer.newLine();
            }
        } catch (IOException ignored) {
        }
    }

    private static final class ReviewLocation {
        private final JsonObject profile;
        private final JsonArray reviews;
        private final JsonObject review;
        private final int index;

        private ReviewLocation(JsonObject profile, JsonArray reviews,
                JsonObject review, int index) {
            this.profile = profile;
            this.reviews = reviews;
            this.review = review;
            this.index = index;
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
