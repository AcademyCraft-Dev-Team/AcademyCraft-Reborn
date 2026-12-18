#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform FlowView {
    mat4 ViewProjection;
    vec4 PixelSize;
};
layout(location = 0) in vec2 UV0;
layout(location = 1) in vec3 Position;
layout(location = 2) in vec4 Color;
layout(location = 3) in float MarkerSize;
layout(location = 0) out vec2 markerUv;
layout(location = 1) out vec4 markerColor;
void main() {
    gl_Position = ViewProjection * vec4(Position, 1.0);
    gl_Position.xy += UV0 * MarkerSize * PixelSize.xy * gl_Position.w;
    markerUv = UV0;
    markerColor = Color;
}
