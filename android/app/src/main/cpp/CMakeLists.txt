cmake_minimum_required(VERSION 3.22.1)
project(qmsched C)

add_library(qmsched SHARED qmsched.c)
# Android 15+ 16 KB 页面大小要求：确保 ELF LOAD 段按 16 KB 对齐
target_link_options(qmsched PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(qmsched log)