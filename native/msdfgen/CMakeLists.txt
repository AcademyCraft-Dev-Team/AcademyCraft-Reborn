cmake_minimum_required(VERSION 3.15)
project(academy_msdfgen LANGUAGES CXX)

set(MSDFGEN_ROOT ${CMAKE_CURRENT_SOURCE_DIR}/../../thirdparty/msdfgen)
add_library(academy_msdfgen SHARED
    src/academy_msdfgen.cpp
    ${MSDFGEN_ROOT}/core/Contour.cpp
    ${MSDFGEN_ROOT}/core/DistanceMapping.cpp
    ${MSDFGEN_ROOT}/core/EdgeHolder.cpp
    ${MSDFGEN_ROOT}/core/MSDFErrorCorrection.cpp
    ${MSDFGEN_ROOT}/core/Projection.cpp
    ${MSDFGEN_ROOT}/core/Scanline.cpp
    ${MSDFGEN_ROOT}/core/Shape.cpp
    ${MSDFGEN_ROOT}/core/contour-combiners.cpp
    ${MSDFGEN_ROOT}/core/convergent-curve-ordering.cpp
    ${MSDFGEN_ROOT}/core/edge-coloring.cpp
    ${MSDFGEN_ROOT}/core/edge-segments.cpp
    ${MSDFGEN_ROOT}/core/edge-selectors.cpp
    ${MSDFGEN_ROOT}/core/equation-solver.cpp
    ${MSDFGEN_ROOT}/core/msdf-error-correction.cpp
    ${MSDFGEN_ROOT}/core/msdfgen.cpp
)
target_compile_features(academy_msdfgen PRIVATE cxx_std_11)
target_compile_definitions(academy_msdfgen PRIVATE MSDFGEN_USE_CPP11 MSDFGEN_PUBLIC=)
target_include_directories(academy_msdfgen PRIVATE ${MSDFGEN_ROOT})
if(NOT ANDROID)
    find_package(JNI REQUIRED)
    target_include_directories(academy_msdfgen PRIVATE ${JNI_INCLUDE_DIRS})
endif()
set_target_properties(academy_msdfgen PROPERTIES
    CXX_VISIBILITY_PRESET hidden
    VISIBILITY_INLINES_HIDDEN YES
    LIBRARY_OUTPUT_DIRECTORY ${CMAKE_CURRENT_BINARY_DIR}
    LIBRARY_OUTPUT_DIRECTORY_RELEASE ${CMAKE_CURRENT_BINARY_DIR}
    RUNTIME_OUTPUT_DIRECTORY ${CMAKE_CURRENT_BINARY_DIR}
    RUNTIME_OUTPUT_DIRECTORY_RELEASE ${CMAKE_CURRENT_BINARY_DIR}
    ARCHIVE_OUTPUT_DIRECTORY ${CMAKE_CURRENT_BINARY_DIR}
    ARCHIVE_OUTPUT_DIRECTORY_RELEASE ${CMAKE_CURRENT_BINARY_DIR}
)
