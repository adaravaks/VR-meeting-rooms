cmake_minimum_required(VERSION 3.16)
project(MeetingCore LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(MSVC)
    add_compile_options(/utf-8 /W4)      # исходники в UTF-8
else()
    add_compile_options(-Wall -Wextra)
endif()

add_library(meeting_core STATIC
    src/meeting_types.cpp
    src/seating.cpp
    src/speak_queue.cpp
    src/protocol.cpp
    src/meeting_log.cpp)
target_include_directories(meeting_core PUBLIC include)

add_executable(meeting_demo src/main.cpp)
target_link_libraries(meeting_demo PRIVATE meeting_core)
# Примеры журналов копируются рядом с программой, чтобы её можно было запустить без аргументов
add_custom_command(TARGET meeting_demo POST_BUILD
    COMMAND ${CMAKE_COMMAND} -E copy_directory ${CMAKE_CURRENT_SOURCE_DIR}/data $<TARGET_FILE_DIR:meeting_demo>/data)

add_executable(meeting_tests tests/tests.cpp)
target_link_libraries(meeting_tests PRIVATE meeting_core)

enable_testing()
add_test(NAME algorithms COMMAND meeting_tests)
