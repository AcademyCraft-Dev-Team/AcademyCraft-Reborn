#version 330
#extension GL_ARB_separate_shader_objects : require

#include <academy:darkmatter_feather.glsl>

layout(location = 0) in vec2 texCoord;
layout(location = 1) in vec4 vertexColor;
layout(location = 0) out vec4 fragColor;

void main() {
    float along = mix(0.12, 1.0, texCoord.x);
    vec4 feather = academyDarkmatterFeather(vec2(texCoord.y, along), 0.37, 0.12);
    float alpha = vertexColor.a * feather.a;
    if (alpha < 0.002) discard;
    float across = abs(texCoord.y * 2.0 - 1.0 - academyFeatherShaftX(along));
    float vaneShade = smoothstep(0.18, 0.8, across) * 0.025;
    vec3 pearl = clamp(feather.rgb - vaneShade, vec3(0.70), vec3(0.98));
    fragColor = vec4(vertexColor.rgb * pearl, alpha);
}
