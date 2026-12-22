#version 150

uniform sampler2D InSampler;

in vec2 texCoord;

out vec4 fragColor;

void main() {
    // Radial heat-wave chromatic aberration bursting outward from center
    vec2 center = vec2(0.5, 0.5);
    vec2 dir = texCoord - center;
    float dist = length(dir);
    vec2 radialShift = dir * (0.012 + dist * 0.014);

    float r = texture(InSampler, clamp(texCoord + radialShift, 0.001, 0.999)).r;
    float g = texture(InSampler, texCoord).g;
    float b = texture(InSampler, clamp(texCoord - radialShift, 0.001, 0.999)).b;
    vec3 color = vec3(r, g, b);

    // High-contrast anime furnace impact frame: scorched ink-black shadows & blinding solar gold-white highlights
    float lum = dot(color, vec3(0.299, 0.587, 0.114));
    float solarCurve = smoothstep(0.14, 0.82, lum);

    vec3 scorchBlack = vec3(0.05, 0.01, 0.005);
    vec3 furnaceCrimson = vec3(0.92, 0.16, 0.03);
    vec3 solarGold = vec3(1.0, 0.72, 0.18);
    vec3 blindingWhite = vec3(1.0, 0.98, 0.88);

    vec3 graded;
    if (solarCurve < 0.35) {
        graded = mix(scorchBlack, furnaceCrimson, solarCurve / 0.35);
    } else if (solarCurve < 0.72) {
        graded = mix(furnaceCrimson, solarGold, (solarCurve - 0.35) / 0.37);
    } else {
        graded = mix(solarGold, blindingWhite, (solarCurve - 0.72) / 0.28);
    }

    // Center incandescent bloom punch + blazing crimson perimeter pressure
    float centerGlow = smoothstep(0.75, 0.0, dist);
    graded = mix(graded, blindingWhite, centerGlow * 0.28);

    float edgeBurn = smoothstep(0.32, 0.86, dist);
    graded = mix(graded, vec3(0.22, 0.02, 0.0), edgeBurn * 0.35);

    fragColor = vec4(clamp(graded, 0.0, 1.0), 1.0);
}
