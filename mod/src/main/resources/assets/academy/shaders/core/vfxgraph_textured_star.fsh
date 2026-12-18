#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

layout(location = 0) in vec2 localUv;
layout(location = 1) in vec4 tint;
layout(location = 0) out vec4 fragColor;

void main() {
    vec4 tex = texture(Sampler0, localUv);
    float alpha = tex.a * tint.a;
    if (alpha < 0.004) discard;
    float depth = texture(Sampler1, gl_FragCoord.xy / vec2(textureSize(Sampler1, 0))).r;
    float contact = smoothstep(0.0, max(4.0 * length(vec2(dFdx(depth), dFdy(depth))), 0.001),
            gl_FragCoord.z - depth);
    vec3 rgb = tex.rgb * tint.rgb;
    fragColor = vec4(rgb, alpha * contact);
}
