#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
layout(location = 0) in vec2 localUv;
layout(location = 1) in vec4 tint;
layout(location = 4) flat in float frame;
layout(location = 0) out vec4 fragColor;

vec4 sampleFrame(float index) {
    vec2 tile = vec2(mod(index, 4.0), floor(index / 4.0));
    vec2 texel = 1.0 / vec2(textureSize(Sampler0, 0));
    vec2 uv = tile * 0.25 + mix(0.5 * texel, vec2(0.25) - 0.5 * texel, localUv);
    vec4 sampleColor = texture(Sampler0, uv);
    return vec4(sampleColor.rgb * sampleColor.a, sampleColor.a);
}

void main() {
    float first = floor(frame);
    vec4 color = mix(sampleFrame(first), sampleFrame(min(first + 1.0, 15.0)), fract(frame));
    float depth = texture(Sampler1, gl_FragCoord.xy / vec2(textureSize(Sampler1, 0))).r;
    float contact = smoothstep(0.0, max(4.0 * length(vec2(dFdx(depth), dFdy(depth))), 0.001),
            gl_FragCoord.z - depth);
    fragColor = vec4(tint.rgb * color.rgb / max(color.a, 0.0001), tint.a * color.a * contact);
}
