#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform GraphCamera { mat4 View; mat4 Projection; };
layout(location = 0) in vec3 Position;
layout(location = 1) in vec3 InstancePos;
layout(location = 2) in vec3 InstanceVel;
layout(location = 3) in float InstanceSize;
layout(location = 4) in vec4 InstanceColor;
layout(location = 5) in float InstanceRot;
layout(location = 6) in float InstanceSeed;
layout(location = 7) in float InstanceAge;
layout(location = 0) out vec2 texCoord;
layout(location = 1) out vec4 vertexColor;
layout(location = 2) out float sheetAge;

void main() {
    float halfLength = max(length(InstanceVel), 0.00001);
    vec3 normal = InstanceVel / halfLength;
    vec3 reference = abs(normal.y) > 0.95 ? vec3(1, 0, 0) : vec3(0, 1, 0);
    vec3 tangent = normalize(cross(reference, normal));
    vec3 up = cross(normal, tangent);
    vec3 right = tangent * cos(InstanceRot) + up * sin(InstanceRot);
    vec3 along = cross(normal, right);
    vec2 offset = Position.xy * 2.0 - 1.0;
    vec3 world = InstancePos + right * offset.x * halfLength * InstanceSize + along * offset.y * halfLength;
    gl_Position = Projection * View * vec4(world, 1.0);
    texCoord = Position.xy;
    vertexColor = InstanceColor;
    sheetAge = InstanceAge;
}
