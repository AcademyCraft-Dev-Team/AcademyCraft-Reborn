#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform GraphCamera {
    mat4 View;
    mat4 Projection;
};

layout(location = 0) in vec3 Position;
layout(location = 1) in vec3 InstancePos;
layout(location = 3) in float InstanceSize;
layout(location = 4) in vec4 InstanceColor;
layout(location = 5) in float InstanceRot;
layout(location = 7) in float InstanceAge;
layout(location = 0) out vec2 localUv;
layout(location = 1) out vec4 tint;
layout(location = 4) flat out float frame;

void main() {
    vec4 viewPos = View * vec4(InstancePos, 1.0);
    vec2 offset = (Position.xy * 2.0 - 1.0) * InstanceSize;
    float c = cos(InstanceRot), s = sin(InstanceRot);
    viewPos.xy += mat2(c, s, -s, c) * offset;
    gl_Position = Projection * viewPos;
    localUv = vec2(Position.x, 1.0 - Position.y);
    frame = clamp(InstanceAge, 0.0, 1.0) * 15.0;
    tint = InstanceColor;
}
