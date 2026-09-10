package gg.vape.profileapi;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ProfileApiServerIntegrationTest {
    private Path dataDirectory;
    private String api;

    @Before
    public void startServer() throws Exception {
        dataDirectory = Files.createTempDirectory("profile-api-test");
        System.setProperty("vape.profileApi.dataDirectory", dataDirectory.toString());
        System.setProperty("vape.profileApi.port", "0");
        ProfileApiServer.start();
        api = "http://127.0.0.1:" + ProfileApiServer.getPort() + "/api/v1/token";
    }

    @After
    public void stopServer() {
        ProfileApiServer.stop();
        System.clearProperty("vape.profileApi.dataDirectory");
        System.clearProperty("vape.profileApi.port");
    }

    @Test
    public void persistsPrivateSettingsPublicProfilesAndReviews() throws Exception {
        assertTrue(request("GET", "/authenticated", null).get("successful").getAsBoolean());

        JsonObject userData = new JsonObject();
        userData.add("friends", new com.google.gson.JsonArray());
        com.google.gson.JsonArray otherData = new com.google.gson.JsonArray();
        otherData.add("persisted");
        userData.add("otherData", otherData);
        assertTrue(data(request("POST", "/profile/private/save/user/", userData)).getAsBoolean());

        JsonObject settings = new JsonObject();
        settings.addProperty("enabled", true);
        assertTrue(data(request("POST", "/settings/save/global", settings)).getAsBoolean());
        assertTrue(data(request("GET", "/settings/load/global", null))
                .getAsJsonObject().get("enabled").getAsBoolean());

        JsonObject create = new JsonObject();
        create.addProperty("name", "Persistent profile");
        create.addProperty("vapeVersion", "4.21");
        create.addProperty("description", "integration");
        com.google.gson.JsonArray tags = new com.google.gson.JsonArray();
        tags.add("combat");
        create.add("tags", tags);
        create.addProperty("listed", true);
        create.addProperty("anonymous", false);
        create.addProperty("shareCodeFriendsOnly", false);
        JsonObject profileData = new JsonObject();
        JsonObject macros = new JsonObject();
        macros.addProperty("example", "value");
        profileData.add("macros", macros);
        create.add("profileData", profileData);
        JsonObject profile = data(request("POST", "/profile/public/create", create)).getAsJsonObject();
        long profileId = profile.get("profileId").getAsLong();
        assertEquals("value", profile.getAsJsonObject("data")
                .getAsJsonObject("macros").get("example").getAsString());
        assertNotNull(profile.getAsJsonObject("metadata").get("shareCode"));

        JsonObject edit = new JsonObject();
        edit.addProperty("profileId", profileId);
        edit.addProperty("description", "edited");
        edit.add("tags", new com.google.gson.JsonArray());
        JsonObject edited = data(request("POST", "/profile/public/edit", edit)).getAsJsonObject();
        assertEquals("edited", edited.get("description").getAsString());
        assertEquals("combat", edited.getAsJsonArray("tags").get(0).getAsString());

        JsonObject regenerate = new JsonObject();
        regenerate.addProperty("profileId", profileId);
        assertNotNull(data(request("POST", "/profile/public/regenerate/sharecode", regenerate))
                .getAsJsonObject().get("shareCode"));

        JsonObject listing = new JsonObject();
        listing.addProperty("mode", "newest");
        listing.addProperty("page", 0);
        listing.addProperty("search", "Persistent");
        listing.add("tags", tags);
        assertEquals(1, data(request("POST", "/profile/public/list", listing))
                .getAsJsonObject().getAsJsonArray("content").size());

        api = api.replace("/token", "/reviewer");
        JsonObject reviewPayload = new JsonObject();
        reviewPayload.addProperty("profileId", profileId);
        reviewPayload.addProperty("liked", true);
        reviewPayload.addProperty("reason", "works");
        JsonObject review = data(request("POST", "/profile/public/review/create", reviewPayload))
                .getAsJsonObject();
        long reviewId = review.get("commentId").getAsLong();
        api = api.replace("/reviewer", "/token");
        assertEquals(1L, data(request("GET", "/profile/public/" + profileId + "/view", null))
                .getAsJsonObject().get("likes").getAsLong());
        assertEquals(reviewId, data(request("GET", "/profile/public/review/view/" + profileId + "/0",
                null)).getAsJsonObject().getAsJsonArray("content").get(0)
                .getAsJsonObject().get("commentId").getAsLong());

        JsonObject responsePayload = new JsonObject();
        responsePayload.addProperty("message", "thanks");
        JsonObject response = data(request("POST", "/profile/public/review/respond/" + reviewId,
                responsePayload)).getAsJsonObject();
        long responseId = response.get("id").getAsLong();
        assertEquals("thanks", response.get("response").getAsString());

        JsonObject report = new JsonObject();
        report.addProperty("reason", "integration report");
        assertTrue(data(request("POST", "/profile/public/reports/create/review/" + reviewId,
                report)).getAsBoolean());
        assertTrue(data(request("POST", "/profile/public/reports/create/response/" + responseId,
                report)).getAsBoolean());

        JsonObject mark = new JsonObject();
        mark.addProperty("profileId", profileId);
        assertTrue(data(request("POST", "/profile/public/review/mark/all", mark)).getAsBoolean());
        assertTrue(data(request("DELETE", "/profile/public/review/delete/response/" + responseId,
                null)).getAsBoolean());

        JsonObject download = data(request("GET", "/profile/public/" + profileId + "/download", null))
                .getAsJsonObject();
        assertEquals("value", download.getAsJsonObject("data")
                .getAsJsonObject("macros").get("example").getAsString());
        assertEquals(profileId, download.getAsJsonObject("metadata")
                .get("publicProfileId").getAsLong());
        assertEquals("value", data(request("GET", "/profile/public/" + profileId + "/update", null))
                .getAsJsonObject().getAsJsonObject("data").getAsJsonObject("macros")
                .get("example").getAsString());

        ProfileApiServer.stop();
        ProfileApiServer.start();
        api = "http://127.0.0.1:" + ProfileApiServer.getPort() + "/api/v1/token";
        assertEquals("Persistent profile", data(request("GET",
                "/profile/public/" + profileId + "/view", null))
                .getAsJsonObject().get("name").getAsString());
        assertEquals("persisted", data(request("GET", "/profile/private/all", null))
                .getAsJsonObject().getAsJsonArray("otherData").get(0).getAsString());
        assertTrue(Files.isRegularFile(dataDirectory.resolve("public-data-v1.json")));
    }

    @Test
    public void rejectsWrongMethodsAndNonExactRoutesWithValidEnvelope() throws Exception {
        JsonObject wrongMethod = request("GET", "/profile/public/create", null);
        assertFalse(wrongMethod.get("successful").getAsBoolean());
        JsonObject wrongRoute = request("GET", "/profile/public/tags/extra", null);
        assertFalse(wrongRoute.get("successful").getAsBoolean());
    }

    @Test
    public void persistsAndDeletesOfflineProfiles() throws Exception {
        String localId = UUID.randomUUID().toString();
        String profileId = UUID.randomUUID().toString();
        JsonObject profile = new JsonObject();
        profile.addProperty("uuid", localId);
        profile.addProperty("profileId", profileId);
        profile.addProperty("name", "Offline profile");
        profile.addProperty("vapeVersion", "4.21");
        profile.addProperty("visible", false);
        JsonObject profileData = new JsonObject();
        profileData.addProperty("sortOrder", 2);
        com.google.gson.JsonArray macros = new com.google.gson.JsonArray();
        macros.add("offline-macro");
        profileData.add("macros", macros);
        profile.add("data", profileData);

        JsonObject savePayload = new JsonObject();
        com.google.gson.JsonArray updated = new com.google.gson.JsonArray();
        updated.add(profile);
        savePayload.add("updatedProfiles", updated);
        savePayload.add("deletedProfiles", new com.google.gson.JsonArray());
        assertTrue(data(request("POST", "/profile/private/save/profile/", savePayload))
                .getAsJsonObject().has(profileId));

        ProfileApiServer.stop();
        ProfileApiServer.start();
        api = "http://127.0.0.1:" + ProfileApiServer.getPort() + "/api/v1/token";
        JsonObject loaded = data(request("GET", "/profile/private/all", null))
                .getAsJsonObject().getAsJsonObject("profiles").getAsJsonObject(profileId);
        assertFalse(loaded.get("visible").getAsBoolean());
        assertEquals(2, loaded.getAsJsonObject("data").get("sortOrder").getAsInt());
        assertEquals("offline-macro", loaded.getAsJsonObject("data")
                .getAsJsonArray("macros").get(0).getAsString());

        JsonObject deletePayload = new JsonObject();
        deletePayload.add("updatedProfiles", new com.google.gson.JsonArray());
        com.google.gson.JsonArray deleted = new com.google.gson.JsonArray();
        deleted.add(profileId);
        deletePayload.add("deletedProfiles", deleted);
        data(request("POST", "/profile/private/save/profile/", deletePayload));
        assertFalse(data(request("GET", "/profile/private/all", null))
                .getAsJsonObject().getAsJsonObject("profiles").has(profileId));
    }

    private JsonObject request(String method, String route, JsonObject body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(api + route).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(3000);
        connection.setReadTimeout(3000);
        if (body != null) {
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            try (DataOutputStream output = new DataOutputStream(connection.getOutputStream())) {
                output.write(bytes);
            }
        }
        assertEquals(200, connection.getResponseCode());
        StringBuilder json = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                connection.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) json.append(line);
        }
        return new JsonParser().parse(json.toString()).getAsJsonObject();
    }

    private JsonElement data(JsonObject envelope) {
        assertTrue(envelope.toString(), envelope.get("successful").getAsBoolean());
        return envelope.get("data");
    }
}
