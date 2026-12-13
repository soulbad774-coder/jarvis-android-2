# The echo canceller JARVIS uses to let the user talk over a reply on the loudspeaker.
cmake_minimum_required(VERSION 3.22.1)
project(jarvis_aec C)

add_library(jarvis_aec SHARED
    aec_jni.c
    speexdsp/mdf.c
    speexdsp/preprocess.c
    speexdsp/filterbank.c
    speexdsp/fftwrap.c
    speexdsp/kiss_fft.c
    speexdsp/kiss_fftr.c)
target_include_directories(jarvis_aec PRIVATE speexdsp speexdsp/include)
target_compile_definitions(jarvis_aec PRIVATE HAVE_CONFIG_H)
target_compile_options(jarvis_aec PRIVATE -O2 -ffast-math -Wno-unused-parameter)
target_link_libraries(jarvis_aec m)
# 16 KB pages (newer Android versions require it for native libraries).
target_link_options(jarvis_aec PRIVATE "-Wl,-z,max-page-size=16384")
