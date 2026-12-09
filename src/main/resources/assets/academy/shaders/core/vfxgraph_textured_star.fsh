#version 330

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

in vec2 localUv;
in vec4 tint;
out vec4 fragColor;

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
