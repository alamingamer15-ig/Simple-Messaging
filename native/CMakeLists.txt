cmake_minimum_required(VERSION 3.16)
project(simple_messaging_native_tests LANGUAGES CXX)

add_library(simple_messaging_rtc STATIC rtc_session.cpp upnp_igd.cpp logger.cpp)
target_include_directories(simple_messaging_rtc PUBLIC ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_features(simple_messaging_rtc PUBLIC cxx_std_17)
target_compile_options(simple_messaging_rtc PRIVATE -Wall -Wextra -Wpedantic)

include(CTest)
if(BUILD_TESTING)
    add_executable(rtc_session_tests tests/rtc_session_test.cpp)
    target_link_libraries(rtc_session_tests PRIVATE simple_messaging_rtc)
    add_test(NAME rtc_session_tests COMMAND rtc_session_tests)
endif()
