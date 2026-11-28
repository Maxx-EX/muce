cmake_minimum_required(VERSION 3.22.1)

project(wuding_core C)

add_library(wuding_core SHARED
        wuding_core.c)

target_compile_options(wuding_core PRIVATE
        -O2 -Wall -Wextra -fvisibility=hidden
        -DWD_ABI_NAME="${ANDROID_ABI}")

find_library(log-lib log)
target_link_libraries(wuding_core ${log-lib})
