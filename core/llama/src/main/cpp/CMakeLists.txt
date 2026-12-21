cmake_minimum_required(VERSION 3.22)
project(aidict_llama C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    # 编译 android_armv8.0 / 8.2(dotprod) / 8.6(i8mm) / 9.x 等多个 CPU 变体，运行时按 CPU 特性自动选最快的
    set(GGML_CPU_ALL_VARIANTS ON)
    set(GGML_CPU_KLEIDIAI ON)
    set(GGML_OPENMP ON)
elseif(ANDROID_ABI STREQUAL "x86_64")
    # 仅供模拟器测试：单一 AVX2 版本，缩短编译时间
    set(GGML_CPU_ALL_VARIANTS OFF)
    set(GGML_AVX ON)
    set(GGML_AVX2 ON)
    set(GGML_FMA ON)
    set(GGML_F16C ON)
    set(GGML_OPENMP OFF)
endif()

set(LLAMA_SRC ${CMAKE_CURRENT_LIST_DIR}/llama.cpp)
add_subdirectory(${LLAMA_SRC} build-llama)

add_library(aidict_llama SHARED llama_jni.cpp llama_session.cpp)
target_include_directories(aidict_llama PRIVATE ${LLAMA_SRC}/common ${LLAMA_SRC}/include ${LLAMA_SRC}/ggml/include)
target_link_libraries(aidict_llama llama llama-common android log)
target_link_options(aidict_llama PRIVATE "-Wl,-z,max-page-size=16384")
