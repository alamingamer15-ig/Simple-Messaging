cmake_minimum_required(VERSION 3.22.1)
project(simplemessaging LANGUAGES CXX)

get_filename_component(REPOSITORY_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../" ABSOLUTE)

add_library(simplemessaging SHARED
    jni_bridge.cpp
    ${REPOSITORY_ROOT}/native/rtc_session.cpp
    ${REPOSITORY_ROOT}/native/upnp_igd.cpp\n    ${REPOSITORY_ROOT}/native/logger.cpp
)

target_include_directories(simplemessaging PRIVATE
    ${REPOSITORY_ROOT}/native
)

target_compile_features(simplemessaging PRIVATE cxx_std_17)
target_compile_options(simplemessaging PRIVATE -Wall -Wextra -Wpedantic)

find_library(log-lib log)
target_link_libraries(simplemessaging ${log-lib})
