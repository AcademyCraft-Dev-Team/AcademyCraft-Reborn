#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 markerUv;
layout(location = 1) in vec4 markerColor;
layout(location = 0) out vec4 fragColor;
void main() {
    float edge = abs(markerUv.x) + abs(markerUv.y) - 0.78;
    float aa = max(fwidth(edge), 0.001);
    float outline = 1.0 - smoothstep(0.6 * aa, 1.6 * aa, abs(edge));
    fragColor = vec4(markerColor.rgb, markerColor.a * outline);
}
