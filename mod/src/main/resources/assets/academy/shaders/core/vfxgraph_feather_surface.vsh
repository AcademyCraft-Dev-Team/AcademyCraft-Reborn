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
layout(location = 8) in vec3 InstanceNormal;
layout(location = 9) in vec4 InstanceClipPlane;
layout(location = 10) in float InstancePenetration;
layout(location = 0) out vec2 texCoord;
layout(location = 1) out vec4 vertexColor;
layout(location = 2) out float materialPhase;
layout(location = 3) out float edgeActivity;
layout(location = 4) out float surfaceBoundary;
layout(location = 5) out float materialPenetration;

void main() {
    float featherLength = max(length(InstanceVel), 0.00001);
    vec3 axis = InstanceVel / featherLength;
    vec3 side = normalize(cross(axis, InstanceNormal));
    vec3 normal = normalize(cross(side, axis));
    vec3 right = side * cos(InstanceRot) + normal * sin(InstanceRot);
    float u = Position.x * 2.0 - 1.0;
    float v = Position.y;
    float camber = sin(v * 3.14159265) * (0.055 + InstanceAge * 0.025);
    vec3 world = InstancePos + axis * v * featherLength
            + right * u * InstanceSize * featherLength * 0.5
            + normal * featherLength * (camber + u * u * 0.018);
    gl_Position = Projection * View * vec4(world, 1.0);
    texCoord = Position.xy;
    vertexColor = InstanceColor;
    materialPhase = InstanceSeed * 0.6180339;
    edgeActivity = InstanceAge;
    surfaceBoundary = dot(InstanceClipPlane.xyz, world) + InstanceClipPlane.w;
    materialPenetration = InstancePenetration;
}
