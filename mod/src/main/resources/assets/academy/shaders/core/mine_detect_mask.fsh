#version 330
#extension GL_ARB_separate_shader_objects : require
layout(location = 0) in vec4 oreColor;
layout(location = 1) flat in float inRange;
layout(location = 0) out vec4 fragColor;

void main() {
    if (inRange < 0.5) discard;
    fragColor = oreColor;
}
