#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
layout(location = 0) in vec2 texCoord;
layout(location = 1) in vec4 vertexColor;
layout(location = 2) in float sheetAge;
layout(location = 0) out vec4 fragColor;

void main() {
    float across = texCoord.x * 2.0 - 1.0;
    float along = texCoord.y;
    float endFade = smoothstep(0.0, 0.025, along) * (1.0 - smoothstep(0.78, 1.0, along));
    float front = mix(0.13, 1.06, smoothstep(0.0, 0.66, sheetAge));
    float back = front - (0.112 * across * across + 0.034 * across) - along;
    float aa = max(fwidth(back) * 0.75, 0.001);
    float tip = 1.0 - smoothstep(0.78, 1.0, abs(across));
    float edge = smoothstep(-aa, aa, back);
    float core = edge * (1.0 - smoothstep(0.015 * tip, 0.015 * tip + aa, back));
    float shoulder = edge * (1.0 - smoothstep(0.026 * tip, 0.082 * tip + aa, back));
    float grain = texture(Sampler0, vec2(texCoord.x * 3.2, along * 5.0 - sheetAge)).r;
    float wake = edge * (1.0 - smoothstep(0.03, 0.16 * tip + 0.031, back)) * (0.45 + 0.55 * grain);
    float echoDist = abs(back - (0.104 - 0.025 * across));
    float echo = (1.0 - smoothstep(0.003, 0.003 + aa, echoDist))
            * smoothstep(-0.88, -0.66, across) * (1.0 - smoothstep(0.12, 0.50, across));

    float alpha = vertexColor.a * tip * endFade * max(core, shoulder * 0.70 + wake * 0.14 + echo * 0.27);
    if (alpha < 0.001) discard;

    float white = mix(0.34, 0.99, core);
    fragColor = vec4(vec3(white), alpha);
}
