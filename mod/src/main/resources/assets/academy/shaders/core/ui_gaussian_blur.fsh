#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;

layout(std140) uniform BlurInfo {
    vec2 OutSize;
    vec2 BlurDir;
    int SampleCount;
    vec4 Samples[24];
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 stepSize = BlurDir / OutSize;
    vec4 color = texture(Sampler0, texCoord) * Samples[0].z;
    for (int i = 1; i < SampleCount; i++) {
        vec2 delta = stepSize * Samples[i].x;
        color += (texture(Sampler0, texCoord + delta) + texture(Sampler0, texCoord - delta)) * Samples[i].z;
    }
    fragColor = color;
}
