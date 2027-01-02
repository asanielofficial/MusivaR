// Thin JNI layer over the Discord Social SDK, used only for Rich Presence through the installed Discord app
// (no sign-in). Every function is called on Android's main thread, which is also where callbacks are run.
#define DISCORDPP_IMPLEMENTATION
#include "discordpp.h"

#include <jni.h>
#include <memory>
#include <string>

namespace {

std::shared_ptr<discordpp::Client> client;
std::string lastError;
int updateState = 0; // 0 nothing sent, 1 waiting, 2 accepted, 3 refused

// Text arrives as UTF-8 bytes: JNI's own string conversion mangles emoji.
std::string text(JNIEnv* env, jbyteArray bytes) {
    if (bytes == nullptr) return {};
    const jsize length = env->GetArrayLength(bytes);
    std::string out(static_cast<size_t>(length), '\0');
    if (length > 0) env->GetByteArrayRegion(bytes, 0, length, reinterpret_cast<jbyte*>(&out[0]));
    return out;
}

} // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_varispeed_player_discord_DiscordBridge_start(JNIEnv*, jobject, jlong applicationId) {
    if (client) return;
    client = std::make_shared<discordpp::Client>();
    client->SetApplicationId(static_cast<uint64_t>(applicationId));
}

JNIEXPORT void JNICALL
Java_com_varispeed_player_discord_DiscordBridge_update(
    JNIEnv* env, jobject, jbyteArray details, jbyteArray state, jbyteArray image, jbyteArray imageText,
    jlong startMs, jlong endMs) {
    if (!client) return;
    discordpp::Activity activity;
    activity.SetType(discordpp::ActivityTypes::Listening);
    activity.SetStatusDisplayType(discordpp::StatusDisplayTypes::State);
    activity.SetDetails(text(env, details));
    activity.SetState(text(env, state));

    discordpp::ActivityAssets assets;
    const std::string url = text(env, image);
    if (!url.empty()) assets.SetLargeImage(url);
    const std::string caption = text(env, imageText);
    if (!caption.empty()) assets.SetLargeText(caption);
    if (!url.empty() || !caption.empty()) activity.SetAssets(assets);

    if (startMs > 0) {
        discordpp::ActivityTimestamps times;
        times.SetStart(static_cast<uint64_t>(startMs));
        if (endMs > startMs) times.SetEnd(static_cast<uint64_t>(endMs));
        activity.SetTimestamps(times);
    }

    updateState = 1;
    client->UpdateRichPresence(activity, [](discordpp::ClientResult result) {
        updateState = result.Successful() ? 2 : 3;
        lastError = result.Successful() ? std::string() : result.Error();
    });
}

JNIEXPORT void JNICALL
Java_com_varispeed_player_discord_DiscordBridge_clear(JNIEnv*, jobject) {
    if (!client) return;
    client->ClearRichPresence();
    updateState = 0;
}

JNIEXPORT void JNICALL
Java_com_varispeed_player_discord_DiscordBridge_runCallbacks(JNIEnv*, jobject) {
    discordpp::RunCallbacks();
}

JNIEXPORT jint JNICALL
Java_com_varispeed_player_discord_DiscordBridge_state(JNIEnv*, jobject) {
    return updateState;
}

JNIEXPORT jbyteArray JNICALL
Java_com_varispeed_player_discord_DiscordBridge_error(JNIEnv* env, jobject) {
    const auto length = static_cast<jsize>(lastError.size());
    jbyteArray out = env->NewByteArray(length);
    if (out != nullptr && length > 0) {
        env->SetByteArrayRegion(out, 0, length, reinterpret_cast<const jbyte*>(lastError.data()));
    }
    return out;
}

} // extern "C"
