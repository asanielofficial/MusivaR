# Only configured when CI has fetched the Discord Social SDK into app/libs (see app/build.gradle.kts).
cmake_minimum_required(VERSION 3.22.1)
project(musivar_discord LANGUAGES CXX)

set(SDK ${CMAKE_CURRENT_SOURCE_DIR}/../../../libs/discord)
add_library(discord_partner_sdk SHARED IMPORTED)
set_target_properties(discord_partner_sdk PROPERTIES
    IMPORTED_LOCATION ${SDK}/jni/${ANDROID_ABI}/libdiscord_partner_sdk.so
    INTERFACE_INCLUDE_DIRECTORIES ${SDK}/include)

add_library(musivar_discord SHARED discord_bridge.cpp)
target_compile_features(musivar_discord PRIVATE cxx_std_20)
target_link_libraries(musivar_discord PRIVATE discord_partner_sdk)
target_link_options(musivar_discord PRIVATE -Wl,-z,max-page-size=16384)
