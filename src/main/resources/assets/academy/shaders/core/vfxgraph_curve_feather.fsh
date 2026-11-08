#version 330
#moj_import <academy:darkmatter_feather.glsl>

in vec2 texCoord;
in vec4 vertexColor;
out vec4 fragColor;

void main() {
    // Curve-strip U follows the quill, while V spans its two overlapping vanes.
    vec4 feather = academyDarkmatterFeather(vec2(texCoord.y, texCoord.x), 0.37, 0.12);
    float alpha = vertexColor.a * feather.a;
    if (alpha < 0.002) discard;
    float across = abs(texCoord.y * 2.0 - 1.0 - academyFeatherShaftX(texCoord.x));
    float vaneShade = smoothstep(0.18, 0.8, across) * 0.025;
    vec3 pearl = clamp(feather.rgb - vaneShade, vec3(0.70), vec3(0.98));
    fragColor = vec4(vertexColor.rgb * pearl, alpha);
}
