#version 330

layout(std140) uniform GraphCamera {
    mat4 View;
    mat4 Projection;
};

in vec3 Position;
in vec3 InstancePos;
in float InstanceSize;
in float InstanceRot;
in vec4 InstanceColor;
in float InstanceAge;
out vec2 localUv;
flat out float frame;
out vec4 tint;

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
