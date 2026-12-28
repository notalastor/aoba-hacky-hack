#version 330
#extension GL_ARB_separate_shader_objects : require

// Effect pass over the finished ESP layer, so every ESP colour gets it.
// params.r = animation phase, params.g = strength / 2, params.b = 0 neon, 1 glint.
uniform sampler2D Sampler0;

layout(location = 0) in vec2 uv;
layout(location = 1) in vec4 params;

layout(location = 0) out vec4 fragColor;

const float TAU = 6.2831853;

void main() {
    vec2 size = vec2(textureSize(Sampler0, 0));
    float scale = max(size.y / 1080.0, 0.5);
    vec2 px = scale / size;
    float phase = params.r;
    float strength = params.g * 2.0;

    vec4 center = texture(Sampler0, uv);
    vec4 near = vec4(0.0);
    vec4 glow = vec4(0.0);
    for (int i = 0; i < 8; i++) {
        float angle = TAU * float(i) / 8.0;
        vec2 dir = vec2(cos(angle), sin(angle)) * px;
        vec4 a = texture(Sampler0, uv + dir * 2.0);
        near += a;
        glow += a * 0.5 + texture(Sampler0, uv + dir * 6.0) * 0.33 + texture(Sampler0, uv + dir * 12.0) * 0.17;
    }
    near /= 8.0;
    glow /= 8.0;
    if (center.a <= 0.0 && glow.a <= 0.0)
        discard;

    // Colour without the alpha, pushed to full brightness.
    vec3 tint = (center.rgb + glow.rgb) / max(center.a + glow.a, 0.0001);
    tint /= max(max(tint.r, max(tint.g, tint.b)), 0.0001);
    // Outlines and the silhouette are more opaque than what surrounds them.
    float rim = clamp((center.a - near.a) * 4.0, 0.0, 1.0);
    float inside = step(0.001, center.a);
    float halo = glow.a * (1.0 - inside * 0.8);

    vec3 rgb;
    float alpha;
    if (params.b < 0.5) {
        float pulse = 0.85 + 0.15 * sin(TAU * phase * 2.0);
        rgb = center.rgb * 0.55;
        alpha = center.a * 0.55;
        rgb = mix(rgb, mix(tint, vec3(1.0), 0.6), rim);
        alpha = max(alpha, rim);
        rgb += tint * halo * 4.5 * strength * pulse;
        alpha += halo * 1.3 * strength;
    } else {
        // Warped, uneven streaks, so it shimmers like the enchantment glint instead of forming a grid.
        vec2 p = uv * size / scale;
        p += 22.0 * vec2(sin(p.y / 47.0 + TAU * phase), sin(p.x / 61.0 - TAU * phase));
        float wide = pow(0.5 + 0.5 * sin(TAU * ((p.x * 0.9 + p.y * 0.45) / 150.0 - phase * 3.0)), 4.0);
        float thin = pow(0.5 + 0.5 * sin(TAU * ((p.x * 0.7 + p.y * 0.6) / 63.0 - phase * 5.0)), 10.0);
        float patchy = 0.55 + 0.45 * sin(p.x / 83.0 - p.y / 59.0 + TAU * phase);
        float sweep = wide * patchy;
        float cross = thin * (1.0 - patchy * 0.6);
        vec3 sheen = mix(tint, vec3(0.72, 0.35, 1.0), 0.75);
        float body = max(inside * min(center.a * 2.5, 1.0), 0.0);
        rgb = center.rgb + body * (sheen * (sweep * 0.8 + cross * 0.6) + vec3(1.0) * sweep * cross * 0.3) * strength;
        alpha = center.a + body * (sweep + cross) * 0.2 * strength;
        rgb = mix(rgb, mix(tint, vec3(1.0), 0.35), rim * 0.8);
        alpha = max(alpha, rim * 0.8);
        rgb += mix(tint, sheen, 0.5) * halo * 1.4 * strength;
        alpha += halo * 0.4 * strength;
    }
    fragColor = vec4(min(rgb, vec3(1.0)), min(alpha, 1.0));
}
