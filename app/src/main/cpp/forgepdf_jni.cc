// JNI bridge: qpdf for structure optimisation / linearisation, MozJPEG for encoding pictures.
#include <jni.h>

#include <csetjmp>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <string>
#include <vector>

#include <qpdf/Pl_Flate.hh>
#include <qpdf/QPDF.hh>
#include <qpdf/QPDFPageDocumentHelper.hh>
#include <qpdf/QPDFWriter.hh>

extern "C" {
#include <jpeglib.h>
}

namespace {

std::string str(JNIEnv* env, jstring s) {
    if (s == nullptr) return {};
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string out(c == nullptr ? "" : c);
    if (c != nullptr) env->ReleaseStringUTFChars(s, c);
    return out;
}

struct JpegError {
    jpeg_error_mgr base;
    jmp_buf jump;
};

void onJpegError(j_common_ptr cinfo) { longjmp(reinterpret_cast<JpegError*>(cinfo->err)->jump, 1); }
void onJpegMessage(j_common_ptr) {}

}  // namespace

extern "C" JNIEXPORT void JNICALL
Java_com_namanbansal_forge_core_pdf_codec_QpdfOptimizer_nativeOptimize(
        JNIEnv* env, jobject, jstring inPath, jstring outPath, jboolean linearize, jstring password) {
    try {
        std::string in = str(env, inPath), out = str(env, outPath), pw = str(env, password);
        Pl_Flate::setCompressionLevel(9);
        QPDF pdf;
        pdf.setSuppressWarnings(true);
        pdf.processFile(in.c_str(), pw.empty() ? nullptr : pw.c_str());
        QPDFPageDocumentHelper(pdf).removeUnreferencedResources();
        QPDFWriter writer(pdf, out.c_str());
        writer.setObjectStreamMode(qpdf_o_generate);
        writer.setCompressStreams(true);
        writer.setRecompressFlate(true);
        writer.setDecodeLevel(qpdf_dl_generalized);
        writer.setLinearization(linearize == JNI_TRUE);
        writer.write();
    } catch (std::exception const& e) {
        env->ThrowNew(env->FindClass("java/io/IOException"), e.what());
    }
}

// pixels are Android ARGB_8888 ints (already flattened on white). Returns null if the encoder rejects them.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_namanbansal_forge_core_pdf_codec_MozJpeg_nativeEncode(
        JNIEnv* env, jobject, jintArray pixels, jint width, jint height, jint quality, jboolean gray) {
    if (width <= 0 || height <= 0 || env->GetArrayLength(pixels) < static_cast<jlong>(width) * height) return nullptr;
    jint* px = env->GetIntArrayElements(pixels, nullptr);
    if (px == nullptr) return nullptr;

    jpeg_compress_struct cinfo{};
    JpegError err{};
    unsigned char* buffer = nullptr;
    unsigned long size = 0;
    const int channels = gray == JNI_TRUE ? 1 : 3;
    std::vector<unsigned char> row(static_cast<size_t>(width) * channels);

    cinfo.err = jpeg_std_error(&err.base);
    err.base.error_exit = onJpegError;
    err.base.output_message = onJpegMessage;
    if (setjmp(err.jump)) {
        jpeg_destroy_compress(&cinfo);
        std::free(buffer);
        env->ReleaseIntArrayElements(pixels, px, JNI_ABORT);
        return nullptr;
    }
    jpeg_create_compress(&cinfo);
    jpeg_mem_dest(&cinfo, &buffer, &size);
    cinfo.image_width = static_cast<JDIMENSION>(width);
    cinfo.image_height = static_cast<JDIMENSION>(height);
    cinfo.input_components = channels;
    cinfo.in_color_space = gray == JNI_TRUE ? JCS_GRAYSCALE : JCS_RGB;
    // MozJPEG defaults: progressive, optimised Huffman tables, trellis quantisation.
    jpeg_set_defaults(&cinfo);
    jpeg_set_quality(&cinfo, quality, TRUE);
    jpeg_start_compress(&cinfo, TRUE);
    while (cinfo.next_scanline < cinfo.image_height) {
        const jint* src = px + static_cast<size_t>(cinfo.next_scanline) * width;
        for (int x = 0; x < width; x++) {
            const unsigned p = static_cast<unsigned>(src[x]);
            const unsigned r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
            if (gray == JNI_TRUE) {
                row[x] = static_cast<unsigned char>((r * 19595 + g * 38470 + b * 7471 + 32768) >> 16);
            } else {
                row[3 * x] = r;
                row[3 * x + 1] = g;
                row[3 * x + 2] = b;
            }
        }
        JSAMPROW rows[1] = {row.data()};
        jpeg_write_scanlines(&cinfo, rows, 1);
    }
    jpeg_finish_compress(&cinfo);
    jpeg_destroy_compress(&cinfo);
    env->ReleaseIntArrayElements(pixels, px, JNI_ABORT);

    jbyteArray result = env->NewByteArray(static_cast<jsize>(size));
    if (result != nullptr) env->SetByteArrayRegion(result, 0, static_cast<jsize>(size), reinterpret_cast<jbyte*>(buffer));
    std::free(buffer);
    return result;
}
