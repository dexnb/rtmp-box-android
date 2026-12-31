cmake_minimum_required(VERSION 3.22.1)

project("rtmpbox" LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(rtmpbox SHARED
  rtmp_jni.cpp
  rtmp-cpp/src/rtmp_server.cpp
)

target_include_directories(rtmpbox PRIVATE
  ${CMAKE_CURRENT_SOURCE_DIR}/rtmp-cpp/include
)

target_compile_options(rtmpbox PRIVATE
  -O2
  -Wall
  -Wextra
  -Wno-unused-parameter
  -fvisibility=hidden
)

target_link_options(rtmpbox PRIVATE
  -Wl,--exclude-libs,ALL
)

target_link_libraries(rtmpbox PRIVATE log)
