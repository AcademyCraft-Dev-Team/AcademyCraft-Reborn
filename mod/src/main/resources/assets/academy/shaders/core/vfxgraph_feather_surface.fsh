#version 330
#extension GL_ARB_separate_shader_objects : require

#include <academy:darkmatter_feather.glsl>
uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
layout(location = 0) in vec2 texCoord;
layout(location = 1) in vec4 vertexColor;
layout(location = 2) in float materialPhase;
layout(location = 3) in float edgeActivity;
layout(location = 4) in float surfaceBoundary;
layout(location = 5) in float materialPenetration;
layout(location = 0) out vec4 fragColor;

void main() {
    float shaft = academyFeatherShaftX(texCoord.y);
    float rootWidth = mix(0.72, 1.0, smoothstep(0.02, 0.30, texCoord.y));
    vec2 featherUv = vec2(((texCoord.x * 2.0 - 1.0 - shaft) / rootWidth + shaft + 1.0) * 0.5, texCoord.y);
    vec4 feather = academyDarkmatterFeather(featherUv, materialPhase, edgeActivity);
    float alpha = vertexColor.a * feather.a;
    alpha *= mix(smoothstep(0.0, 0.04, surfaceBoundary), 1.0, clamp(materialPenetration, 0.0, 1.0));
    vec2 screenUv = gl_FragCoord.xy / textureSize(Sampler1, 0);
    alpha *= smoothstep(0.0, 0.000015, gl_FragCoord.z - texture(Sampler1, screenUv).r);
    if (alpha < 0.002) discard;
    fragColor = vec4(vertexColor.rgb * feather.rgb, alpha);
}
