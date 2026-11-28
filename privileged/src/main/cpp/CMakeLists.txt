cmake_minimum_required(VERSION 3.22.1)
project(obmevdev C)

add_library(obmevdev SHARED evdev.c)

# Reproducible output: no absolute source paths in the binary and no build id note.
target_compile_options(obmevdev PRIVATE
    -Wall -Wextra -Werror
    -ffile-prefix-map=${CMAKE_SOURCE_DIR}=.
    -ffile-prefix-map=${CMAKE_BINARY_DIR}=.)
target_link_options(obmevdev PRIVATE -Wl,--build-id=none)
