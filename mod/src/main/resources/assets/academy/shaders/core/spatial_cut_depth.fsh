#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;

layout(location = 16) noperspective in float maskCoverage;
layout(location = 0) out vec4 fragColor;

const float DEPTH_EPSILON = 1.0e-5;

void main() {
    if (!(abs(maskCoverage) > 0.0001 && abs(maskCoverage) <= 1.0)) discard;
    ivec2 textureSizePixels = textureSize(Sampler0, 0);
    ivec2 pixel = clamp(
            ivec2(gl_FragCoord.xy),
            ivec2(0),
            textureSizePixels - ivec2(1));
    float sceneDepth = texelFetch(Sampler0, pixel, 0).r;
    if (!(sceneDepth >= 0.0 && sceneDepth <= 1.0
            && gl_FragCoord.z >= 0.0 && gl_FragCoord.z <= 1.0)) {
        discard;
    }

    if (gl_FragCoord.z > sceneDepth + DEPTH_EPSILON) discard;
    fragColor = vec4(0.0);
}
