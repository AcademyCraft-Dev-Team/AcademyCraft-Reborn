#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Departure;
uniform sampler2D Arrival;
layout(std140) uniform Transition {
    vec4 Phase;
};
layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

vec3 streak(sampler2D scene, float radius, float drift) {
    vec3 sum = vec3(0.0);
    for (int i = -8; i <= 8; ++i) {
        float offset = float(i) / 8.0;
        float weight = 9.0 - abs(float(i));
        sum += texture(scene, texCoord + vec2(0.0, radius * (offset + drift))).rgb * weight;
    }
    return sum / 81.0;
}

void main() {
    float column = floor(gl_FragCoord.x * 0.5);
    float seed = fract(sin(column * 31.7) * 4385.51);
    float drift = sin(Phase.z * 12.0 + seed * 6.28) * 0.12;
    float radius = Phase.x * (0.14 + 0.09 * seed);
    vec3 color;
    if (Phase.y <= 0.0) color = streak(Departure, radius, drift);
    else if (Phase.y >= 1.0) color = streak(Arrival, radius, -drift);
    else color = mix(streak(Departure, radius, drift), streak(Arrival, radius, -drift), Phase.y);
    fragColor = vec4(color + Phase.x * (0.025 + 0.055 * seed), 1.0);
}
