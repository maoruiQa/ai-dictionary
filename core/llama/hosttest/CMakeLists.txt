# Host (Linux/macOS) build of the same inference core used on Android, for testing with a small GGUF.
#   cmake -S core/llama/hosttest -B build-hosttest -DCMAKE_BUILD_TYPE=Release && cmake --build build-hosttest -j
#   build-hosttest/llama_hosttest model.gguf core/ai/build/llama-hosttest
cmake_minimum_required(VERSION 3.22)
project(aidict_llama_hosttest C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(LLAMA_BUILD_COMMON ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

set(SRC ${CMAKE_CURRENT_LIST_DIR}/../src/main/cpp)
add_subdirectory(${SRC}/llama.cpp build-llama)

add_executable(llama_hosttest main.cpp ${SRC}/llama_session.cpp)
target_include_directories(llama_hosttest PRIVATE ${SRC} ${SRC}/llama.cpp/common ${SRC}/llama.cpp/include ${SRC}/llama.cpp/ggml/include ${SRC}/llama.cpp/vendor)
target_link_libraries(llama_hosttest PRIVATE llama llama-common)
