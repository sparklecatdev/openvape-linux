package gg.vape.sync;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import gg.vape.Vape;
import gg.vape.api.ApiHttpClient;
import gg.vape.api.ApiHttpStatusException;
import gg.vape.api.ApiResponse;
import gg.vape.api.ApiServices;
import gg.vape.api.UserDataResponse;
import gg.vape.config.Profile;
import gg.vape.config.SettingsDataType;
import gg.vape.manager.client.OnlineConnectionManager;
import gg.vape.notification.SettingsSyncStatusNotification;
import gg.vape.event.impl.EventTickBase;
import gg.vape.runtime.NativeBridge;
import gg.vape.utils.Base64Util;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public class SyncThread {
    private SyncStoreRequestWorker storeRequestWorker;
    private final SyncDebounceWorker debounceWorker;
    private final AtomicBoolean pendingSave = new AtomicBoolean();
    private final Vape vape;
    private long lastSaveTime;
    private boolean onlineSettingsApplied;

    public SyncThread(Vape vape) {
        this.vape = vape;
        this.debounceWorker = new SyncDebounceWorker();
    }

    public void saveSettings() {
        try {
            SettingsSyncStatusNotification notification = new SettingsSyncStatusNotification();
            if (!this.vape.getPublicProfileSettings().autoSave.getEffectiveValue()) {
                this.vape.getNotificationManager().enqueue(notification, true);
            }

            this.syncOnlineSettings();
            JsonObject[] payloads = this.captureSavePayloads();
            JsonObject settingsPayload = payloads[0];
            JsonObject profilesPayload = payloads[1];
            this.persistLocalBackup(settingsPayload, profilesPayload);
            for (Profile profile : this.vape.getProfilesManager().getProfiles()) {
                profile.setSaveQueued(true);
            }

            ApiResponse<Boolean> settingsResponse = ApiServices.getInstance().getUserDataApi().saveUserData(settingsPayload)
                    .exceptionally(error -> handleSettingsSaveFailure(notification, error))
                    .join();
            this.updateSettingsSaveStatus(notification, settingsResponse);

            ApiResponse<RemoteProfileDataMap> profilesResponse = ApiServices.getInstance().getUserDataApi().saveProfileData(profilesPayload)
                    .exceptionally(error -> handleProfilesSaveFailure(notification, error))
                    .join();
            this.updateProfilesSaveStatus(notification, profilesResponse);
            this.applySavedProfileIds(profilesResponse);

            notification.complete();
            if (notification.hasSaveError() && this.vape.getPublicProfileSettings().autoSave.getEffectiveValue()) {
                this.vape.getNotificationManager().show(notification);
            }
        }
        catch (Exception exception) {
            Vape.logThrowable(exception);
        }
        finally {
            this.pendingSave.set(false);
        }
    }

    private void prepareActiveProfileForSave() {
        Profile activeProfile = this.vape.getProfilesManager().getActiveProfile();
        if (activeProfile != null) {
            activeProfile.captureCurrentState();
            activeProfile.setDirty(true);
        }
    }

    private JsonObject[] captureSavePayloads() throws Exception {
        FutureTask<JsonObject[]> captureTask = new FutureTask<JsonObject[]>(() -> {
            this.prepareActiveProfileForSave();
            return new JsonObject[]{
                    this.buildSettingsPayload(true),
                    this.vape.getProfilesManager().toJson(true)
            };
        });
        EventTickBase.PRE_TICK_EXECUTOR.execute(captureTask);
        return captureTask.get(10L, TimeUnit.SECONDS);
    }

    private void updateSettingsSaveStatus(SettingsSyncStatusNotification notification, ApiResponse<Boolean> response) {
        if (response == null) {
            if (notification.getSettingsSaveStatus() == 1) {
                notification.setSettingsSaveStatus(5);
            }
            return;
        }
        if (response.isSuccessful()) {
            notification.setSettingsSaveStatus(1);
        } else if (isRateLimited(response)) {
            notification.setSettingsSaveStatus(3);
        } else {
            notification.setSettingsSaveStatus(4);
        }
    }

    private void updateProfilesSaveStatus(SettingsSyncStatusNotification notification, ApiResponse<RemoteProfileDataMap> response) {
        if (response == null) {
            if (notification.getProfilesSaveStatus() == 1) {
                notification.setProfilesSaveStatus(5);
            }
            return;
        }
        if (response.isSuccessful()) {
            notification.setProfilesSaveStatus(1);
            for (Profile profile : this.vape.getProfilesManager().getProfiles()) {
                profile.setDirty(false);
            }
        } else if (isRateLimited(response)) {
            notification.setProfilesSaveStatus(3);
        } else {
            notification.setProfilesSaveStatus(4);
            notification.setApiErrorDetail(response.getError());
        }
    }

    private void applySavedProfileIds(ApiResponse<RemoteProfileDataMap> response) {
        if (response == null || !response.isSuccessful()) {
            return;
        }
        RemoteProfileDataMap responseData = response.getData();
        assert responseData != null;
        if (responseData == null) {
            throw new IllegalStateException("Successful profile save response did not include profile data");
        }
        for (Profile profile : this.vape.getProfilesManager().getProfiles()) {
            RemoteProfileData savedProfile = responseData.getProfiles().values().stream()
                    .filter(candidate -> matchesProfileName(profile, candidate))
                    .findFirst()
                    .orElse(null);
            if (savedProfile != null && !savedProfile.getProfileId().equals(profile.getOnlineId())) {
                profile.setOnlineId(savedProfile.getProfileId());
            }
        }
    }

    private static boolean matchesProfileName(Profile profile, RemoteProfileData remoteProfile) {
        String profileName = profile.getName();
        return remoteProfile.getName().equals(profileName)
                || remoteProfile.getName().equals("b64:" + Base64Util.encodeUtf8Base64(profileName));
    }

    private static boolean isRateLimited(ApiResponse<?> response) {
        String error = response.getError();
        return error != null && (error.contains("Slow down") || error.contains("Rate limited"));
    }

    private static ApiResponse<Boolean> handleSettingsSaveFailure(SettingsSyncStatusNotification notification, Throwable error) {
        Throwable cause = rootCause(error);
        if (isConnectivityFailure(cause)) {
            notification.setSettingsSaveStatus(1);
            return null;
        }
        if (cause instanceof ApiHttpStatusException) {
            notification.setSettingsSaveStatus(((ApiHttpStatusException)cause).getStatusCode());
        } else {
            notification.setSettingsSaveStatus(2);
        }
        return null;
    }

    private static ApiResponse<RemoteProfileDataMap> handleProfilesSaveFailure(SettingsSyncStatusNotification notification, Throwable error) {
        Throwable cause = rootCause(error);
        if (isConnectivityFailure(cause)) {
            notification.setProfilesSaveStatus(1);
            return null;
        }
        if (cause instanceof ApiHttpStatusException) {
            notification.setProfilesSaveStatus(((ApiHttpStatusException)cause).getStatusCode());
        } else {
            notification.setProfilesSaveStatus(2);
            if (cause instanceof IOException) {
                notification.setIoExceptionClassName(cause.getClass().getName());
                notification.setIoExceptionMessage(cause.getMessage());
            }
        }
        return null;
    }

    private static boolean isConnectivityFailure(Throwable cause) {
        if (cause instanceof java.net.ConnectException
                || cause instanceof java.net.NoRouteToHostException
                || cause instanceof java.net.SocketTimeoutException
                || cause instanceof java.net.UnknownHostException) {
            return true;
        }
        return cause instanceof java.net.SocketException
                && (cause.getMessage() == null
                || cause.getMessage().toLowerCase().contains("connection refused")
                || cause.getMessage().toLowerCase().contains("reset"));
    }

    private void persistLocalBackup(JsonObject settingsPayload, JsonObject profilesPayload) {
        try {
            JsonObject backup = new JsonObject();
            if (settingsPayload.has("friends")) {
                backup.add("friends", settingsPayload.get("friends"));
            }
            if (settingsPayload.has("otherData")) {
                backup.add("otherdata", settingsPayload.get("otherData"));
            }
            backup.add("profiles", profilesPayload);
            java.nio.file.Path path = java.nio.file.Paths.get(System.getProperty("user.home"), ".vape", "settings.json");
            java.nio.file.Path parent = path.getParent();
            if (parent != null) {
                java.nio.file.Files.createDirectories(parent);
            }
            java.nio.file.Files.write(path, new Gson().toJson(backup).getBytes(StandardCharsets.UTF_8));
        }
        catch (Throwable error) {
            Vape.logThrowable(error);
        }
    }

    private static Throwable rootCause(Throwable throwable) {
        while (throwable.getCause() != null) {
            throwable = throwable.getCause();
        }
        return throwable;
    }

    public void requestSave() {
        this.lastSaveTime = System.currentTimeMillis();
        this.pendingSave.set(false);
        if (this.storeRequestWorker == null) {
            this.storeRequestWorker = new SyncStoreRequestWorker();
            new Thread(this.storeRequestWorker, "Vape settings save worker").start();
        }
        this.storeRequestWorker.requestSave();
    }

    public boolean hasPendingSave() {
        return this.pendingSave.get();
    }

    public long getLastSaveTime() {
        return this.lastSaveTime;
    }

    public void loadConfig() {
        try {
            if (this.vape.getAccountInfo().hasProfilesEnabled()) {
                this.loadRemoteConfig();
            } else {
                this.loadStandaloneConfig();
            }
        }
        catch (Throwable ignored) {
        }
    }

    private void loadRemoteConfig() {
        ApiResponse<UserDataResponse> response = ApiServices.getInstance().getUserDataApi().getUserData()
                .exceptionally(error -> null)
                .join();
        if (response == null || !response.isSuccessful()) {
            return;
        }
        UserDataResponse userData = response.getData();
        assert userData != null;
        if (userData == null) {
            return;
        }

        HashMap<UUID, JsonObject> profiles = new HashMap<UUID, JsonObject>();
        for (RemoteProfileData remoteProfile : userData.getProfiles().values()) {
            profiles.put(remoteProfile.getProfileId(), remoteProfile.toJson());
        }
        this.vape.getPublicProfileManager().replaceProfiles(userData.getPublicProfiles().values());

        JsonObject config = new JsonObject();
        if (userData.getFriends() != null) {
            config.add("friends", userData.getFriends());
        }
        config.add("profiles", ApiHttpClient.GSON.toJsonTree(profiles));
        if (userData.getOtherData() != null) {
            config.add("otherData", userData.getOtherData());
        }
        this.vape.loadConfigData(config, true);
    }

    private void loadStandaloneConfig() {
        JsonObject config = this.readLocalBackup();
        if (config == null) {
            String encodedSettings = NativeBridge.gp("all");
            String decodedSettings = encodedSettings == null
                    ? ""
                    : new String(Base64Util.decodeBase64(encodedSettings), StandardCharsets.UTF_8).trim();
            JsonReader reader = new JsonReader(new StringReader(decodedSettings));
            reader.setLenient(true);
            config = new Gson().fromJson(reader, JsonObject.class);
        }
        if (config == null) {
            return;
        }
        this.vape.loadConfigData(config, false);
        for (Profile profile : this.vape.getProfilesManager().getProfiles()) {
            profile.setDirty(true);
        }
    }

    private JsonObject readLocalBackup() {
        try {
            java.nio.file.Path path = java.nio.file.Paths.get(System.getProperty("user.home"), ".vape", "settings.json");
            if (!java.nio.file.Files.exists(path)) {
                return null;
            }
            String content = new String(java.nio.file.Files.readAllBytes(path), StandardCharsets.UTF_8);
            return new Gson().fromJson(content, JsonObject.class);
        }
        catch (Throwable error) {
            return null;
        }
    }

    public void clearPendingSave() {
        this.pendingSave.set(false);
    }

    public void markDirty() {
        this.pendingSave.set(true);
        this.debounceWorker.markChanged();
    }

    public void start() {
        new Thread(this.debounceWorker, "Vape settings sync worker").start();
    }

    private void syncOnlineSettings() {
        if (!OnlineConnectionManager.INSTANCE.getSettings().hasLoadFailed()) {
            try {
                ApiServices.getInstance().getSettingsApi().saveSettings(SettingsDataType.ONLINE, OnlineConnectionManager.INSTANCE.getSettings().getPayload());
            }
            catch (Exception ignored) {
            }
        }
        try {
            boolean[] onlineSettingsState = NativeBridge.gls();
            boolean shouldApplySettings = onlineSettingsState[0];
            boolean secondaryState = onlineSettingsState[1];
            if (!this.onlineSettingsApplied && shouldApplySettings) {
                OnlineConnectionManager.INSTANCE.getGlobalSettingsController().getCacheData().setPersistenceSuppressed(true);
                OnlineConnectionManager.INSTANCE.getGlobalSettingsController().getCacheData().setValue(secondaryState);
                OnlineConnectionManager.INSTANCE.getGlobalSettingsController().getCacheData().setPersistenceSuppressed(false);
                this.onlineSettingsApplied = true;
            }
            OnlineConnectionManager.INSTANCE.getGlobalSettingsController().save();
        }
        catch (Throwable ignored) {
        }
    }

    public JsonObject buildSettingsPayload(boolean splitProfiles) {
        JsonObject payload = new JsonObject();
        payload.add("friends", this.vape.getFriendManager().toJson());
        payload.add(splitProfiles ? "otherData" : "otherdata", this.vape.getSettingsManager().toJson());
        if (!splitProfiles) {
            payload.add("profiles", this.vape.getProfilesManager().toJson(false));
        }
        return payload;
    }
}
