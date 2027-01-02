#version 330

uniform sampler2D Sampler0;

in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord0) * vertexColor;
#ifdef WRITE_COVERAGE
    if (color.a <= 0.0) discard;
#endif
    fragColor = color;
}
