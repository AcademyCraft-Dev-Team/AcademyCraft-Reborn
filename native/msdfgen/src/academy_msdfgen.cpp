#include <jni.h>
#include <cmath>
#include <cstdint>
#include <limits>
#include "msdfgen.h"

namespace {
struct FtVector {
    long x;
    long y;
};

struct OutlineState {
    msdfgen::Point2 position;
    msdfgen::Contour *contour;
};

msdfgen::Point2 point(const FtVector *points, int index, double scale) {
    return msdfgen::Point2(scale * points[index].x, scale * points[index].y);
}

void lineTo(OutlineState &state, const msdfgen::Point2 &to) {
    if (to != state.position) {
        state.contour->addEdge(msdfgen::EdgeHolder(state.position, to));
        state.position = to;
    }
}

void conicTo(OutlineState &state, const msdfgen::Point2 &control, const msdfgen::Point2 &to) {
    if (to != state.position) {
        state.contour->addEdge(msdfgen::EdgeHolder(state.position, control, to));
        state.position = to;
    }
}

void cubicTo(OutlineState &state, const msdfgen::Point2 &control1,
             const msdfgen::Point2 &control2, const msdfgen::Point2 &to) {
    if (to != state.position
            || msdfgen::crossProduct(control1 - to, control2 - to) != 0.0) {
        state.contour->addEdge(msdfgen::EdgeHolder(state.position, control1, control2, to));
        state.position = to;
    }
}

bool readOutline(msdfgen::Shape &shape, const FtVector *points, int pointCount,
                 const unsigned char *tags, const unsigned short *contours,
                 int contourCount, double scale) {
    if (!points || !tags || !contours || pointCount <= 0 || contourCount <= 0) return false;
    constexpr int onCurve = 1;
    constexpr int conic = 0;
    constexpr int cubic = 2;
    int last = -1;
    for (int contourIndex = 0; contourIndex < contourCount; ++contourIndex) {
        const int first = last + 1;
        last = contours[contourIndex];
        if (last < first || last >= pointCount) return false;
        const int limit = last;
        msdfgen::Point2 start = point(points, first, scale);
        const msdfgen::Point2 lastPoint = point(points, last, scale);
        int current = first;
        int tag = tags[first] & 3;
        if (tag == cubic) return false;
        if (tag == conic) {
            if ((tags[last] & 3) == onCurve) {
                start = lastPoint;
            } else {
                start = (start + lastPoint) / 2.0;
            }
            --current;
        }
        msdfgen::Contour *targetContour = !shape.contours.empty() && shape.contours.back().edges.empty()
                ? &shape.contours.back() : &shape.addContour();
        OutlineState state{start, targetContour};
        while (current < limit) {
            ++current;
            tag = tags[current] & 3;
            if (tag == onCurve) {
                lineTo(state, point(points, current, scale));
                continue;
            }
            if (tag == conic) {
                msdfgen::Point2 control = point(points, current, scale);
                for (;;) {
                    if (current < limit) {
                        ++current;
                        tag = tags[current] & 3;
                        const msdfgen::Point2 next = point(points, current, scale);
                        if (tag == onCurve) {
                            conicTo(state, control, next);
                            break;
                        }
                        if (tag != conic) return false;
                        conicTo(state, control, (control + next) / 2.0);
                        control = next;
                        continue;
                    }
                    conicTo(state, control, start);
                    break;
                }
                continue;
            }
            if (tag != cubic || current + 1 > limit || (tags[current + 1] & 3) != cubic) {
                return false;
            }
            const int control1Index = current;
            const int control2Index = current + 1;
            current += 2;
            const msdfgen::Point2 control1 = point(points, control1Index, scale);
            const msdfgen::Point2 control2 = point(points, control2Index, scale);
            if (current <= limit) {
                cubicTo(state, control1, control2, point(points, current, scale));
            } else {
                cubicTo(state, control1, control2, start);
                break;
            }
        }
        if (state.position != start) lineTo(state, start);
    }
    if (!shape.contours.empty() && shape.contours.back().edges.empty()) {
        shape.contours.pop_back();
    }
    return true;
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_academy_nativebridge_msdf_MsdfGenerator_generate(
        JNIEnv *env, jclass, jlong pointsAddress, jint pointCount, jlong tagsAddress,
        jlong contoursAddress, jint contourCount, jint width, jint height, jdouble scale,
        jdouble left, jdouble bottom, jdouble range, jboolean orientContours, jobject pixels) {
    if (!pointsAddress || !tagsAddress || !contoursAddress || pointCount <= 0
            || contourCount <= 0 || !pixels || width <= 0 || height <= 0
            || !(scale > 0 && range > 0)) return JNI_FALSE;

    const jlong pixelCount = static_cast<jlong>(width) * height;
    if (pixelCount > std::numeric_limits<jint>::max() / 4) return JNI_FALSE;
    auto *out = static_cast<msdfgen::byte *>(env->GetDirectBufferAddress(pixels));
    if (!out || env->GetDirectBufferCapacity(pixels) < pixelCount * 4) return JNI_FALSE;

    try {
        msdfgen::Shape shape;
        if (!readOutline(shape,
                reinterpret_cast<const FtVector *>(pointsAddress), pointCount,
                reinterpret_cast<const unsigned char *>(tagsAddress),
                reinterpret_cast<const unsigned short *>(contoursAddress), contourCount, 1.0)) {
            return JNI_FALSE;
        }
        shape.normalize();
        if (!shape.edgeCount()) return JNI_FALSE;
        if (orientContours) shape.orientContours();
        msdfgen::edgeColoringSimple(shape, 3.0, 0);

        msdfgen::Bitmap<float, 3> bitmap(width, height, msdfgen::Y_DOWNWARD);
        const msdfgen::Projection projection(msdfgen::Vector2(scale), msdfgen::Vector2(-left, -bottom));
        msdfgen::generateMSDF(bitmap, shape, msdfgen::SDFTransformation(projection, msdfgen::Range(range)));

        const auto *rgb = static_cast<const float *>(bitmap);
        for (jlong i = 0; i < pixelCount; ++i) {
            out[0] = msdfgen::pixelFloatToByte(rgb[0]);
            out[1] = msdfgen::pixelFloatToByte(rgb[1]);
            out[2] = msdfgen::pixelFloatToByte(rgb[2]);
            out[3] = 255;
            out += 4;
            rgb += 3;
        }
        return JNI_TRUE;
    } catch (...) {
        return JNI_FALSE;
    }
}
