#version 330

in vec2 texCoord;
in vec4 vertexColor;
out vec4 fragColor;

void main() {
    float edge = abs(texCoord.y * 2.0 - 1.0);
    float alpha = vertexColor.a * (1.0 - smoothstep(0.72, 1.0, edge));
    if (alpha < 0.001) discard;
    fragColor = vec4(vertexColor.rgb, alpha);
}
