# libforgepdf: qpdf (Apache-2.0) + MozJPEG (IJG/BSD) + a small JNI bridge.
# Built by the Android NDK for arm64-v8a, and on the host (x86_64, no SIMD) so unit tests exercise the same code.
cmake_minimum_required(VERSION 3.22.1)
project(forgepdf C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
if(NOT CMAKE_BUILD_TYPE)
  set(CMAKE_BUILD_TYPE Release)
endif()

# ---- MozJPEG (libjpeg API 6.2) -------------------------------------------------------------------------
set(MOZ ${CMAKE_CURRENT_SOURCE_DIR}/third_party/mozjpeg)
set(GEN ${CMAKE_CURRENT_BINARY_DIR}/generated)

set(VERSION 4.1.5)
set(LIBJPEG_TURBO_VERSION_NUMBER 4001005)
set(JPEG_LIB_VERSION 62)
set(MEM_SRCDST_SUPPORTED 1)
set(BITS_IN_JSAMPLE 8)
set(BUILD forge)
set(INLINE "__inline__ __attribute__((always_inline))")
set(THREAD_LOCAL __thread)
set(CMAKE_PROJECT_NAME_FOR_JPEG mozjpeg)
set(SIZE_T ${CMAKE_SIZEOF_VOID_P})
set(HAVE_BUILTIN_CTZL 1)
set(NEON 0)
if(ANDROID AND ANDROID_ABI STREQUAL "arm64-v8a")
  set(NEON 1)
  set(WITH_SIMD 1)
  set(HAVE_VLD1_S16_X3 1)
  set(HAVE_VLD1_U16_X2 1)
  set(HAVE_VLD1Q_U8_X4 1)
  configure_file(${MOZ}/simd/arm/neon-compat.h.in ${GEN}/neon-compat.h)
endif()
configure_file(${MOZ}/jconfig.h.in ${GEN}/jconfig.h)
configure_file(${MOZ}/jconfigint.h.in ${GEN}/jconfigint.h)
configure_file(${MOZ}/jversion.h.in ${GEN}/jversion.h)

set(JPEG_SOURCES jcapimin jcapistd jccoefct jccolor jcdctmgr jchuff jcext jcicc jcinit jcmainct jcmarker jcmaster
  jcomapi jcparam jcphuff jcprepct jcsample jctrans jdapimin jdapistd jdatadst jdatasrc jdcoefct jdcolor jddctmgr
  jdhuff jdicc jdinput jdmainct jdmarker jdmaster jdmerge jdphuff jdpostct jdsample jdtrans jerror jfdctflt jfdctfst
  jfdctint jidctflt jidctfst jidctint jidctred jquant1 jquant2 jutils jmemmgr jmemnobs)
list(TRANSFORM JPEG_SOURCES PREPEND ${MOZ}/)
list(TRANSFORM JPEG_SOURCES APPEND .c)
if(NEON)
  set(S ${MOZ}/simd/arm)
  list(APPEND JPEG_SOURCES ${S}/aarch64/jsimd.c ${S}/aarch64/jchuff-neon.c ${S}/aarch64/jccolext-neon.c)
  foreach(f jccolor jcgray jcphuff jcsample jdcolor jdmerge jdsample jfdctfst jfdctint jidctfst jidctint jidctred jquanti)
    list(APPEND JPEG_SOURCES ${S}/${f}-neon.c)
  endforeach()
  list(REMOVE_ITEM JPEG_SOURCES ${S}/aarch64/jccolext-neon.c) # #included by jccolor-neon.c
else()
  list(APPEND JPEG_SOURCES ${MOZ}/jsimd_none.c)
endif()
add_library(mozjpeg STATIC ${JPEG_SOURCES})
target_include_directories(mozjpeg PUBLIC ${GEN} ${MOZ})
if(NEON)
  target_include_directories(mozjpeg PRIVATE ${MOZ}/simd ${MOZ}/simd/arm)
  target_compile_definitions(mozjpeg PRIVATE NEON_INTRINSICS)
endif()
target_compile_options(mozjpeg PRIVATE -O3 -w)

# ---- qpdf (native crypto, system zlib) -----------------------------------------------------------------
set(QPDF ${CMAKE_CURRENT_SOURCE_DIR}/third_party/qpdf)
set(SIZEOF_SIZE_T ${CMAKE_SIZEOF_VOID_P})
set(QCFG ${GEN}/qpdf/qpdf-config.h)
file(WRITE ${QCFG}.in "#define DEFAULT_CRYPTO \"native\"
#define USE_CRYPTO_NATIVE 1
#define HAVE_INTTYPES_H 1
#define HAVE_STDINT_H 1
#define HAVE_EXTERN_LONG_TIMEZONE 1
#define HAVE_FSEEKO 1
#define HAVE_FSEEKO64 1
#define HAVE_LOCALTIME_R 1
#define HAVE_RANDOM 1
#define HAVE_TM_GMTOFF 1
#define HAVE_OPEN_MEMSTREAM 1
#define SIZEOF_SIZE_T ${SIZEOF_SIZE_T}
")
configure_file(${QCFG}.in ${QCFG} COPYONLY)
file(GLOB QPDF_SOURCES ${QPDF}/libqpdf/*.cc ${QPDF}/libqpdf/*.c)
add_library(qpdf STATIC ${QPDF_SOURCES})
target_include_directories(qpdf PUBLIC ${QPDF}/include PRIVATE ${QPDF}/libqpdf ${GEN})
target_link_libraries(qpdf PUBLIC mozjpeg z)
target_compile_options(qpdf PRIVATE -w -ffunction-sections -fdata-sections)

# ---- JNI bridge -----------------------------------------------------------------------------------------
add_library(forgepdf SHARED forgepdf_jni.cc)
if(NOT ANDROID)
  find_package(JNI REQUIRED)
  target_include_directories(forgepdf PRIVATE ${JNI_INCLUDE_DIRS})
endif()
target_link_libraries(forgepdf PRIVATE qpdf mozjpeg)
target_compile_options(forgepdf PRIVATE -ffunction-sections -fdata-sections)
# Export only the JNI entry points and drop everything unreferenced; 16 KB pages for new devices.
target_link_options(forgepdf PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
