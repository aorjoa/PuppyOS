// Project the Settings portrait onto a shallow, articulated face. Coordinates
// are in boot pixels with the origin between the paws and +z toward the viewer.
#include <metal_stdlib>
using namespace metal;

struct Vertex {
    float4 position [[position]];
    float2 uv;
};

float2 rotatePair(float2 p, float angle) {
    float s = sin(angle), c = cos(angle);
    return float2(c * p.x - s * p.y, s * p.x + c * p.y);
}

float dome(float2 p, float2 radii) {
    float2 v = p / radii;
    return exp(-dot(v, v));
}

vertex Vertex pose(uint id [[vertex_id]], constant float4 &motion [[buffer(0)]]) {
    // 128 x 64 quads. Shared edges have identical UVs at every pose.
    const float2 corners[] = {{0,0}, {1,0}, {0,1}, {0,1}, {1,0}, {1,1}};
    uint cell = id / 6;
    float2 uv = (float2(cell % 128, cell / 128) + corners[id % 6]) / float2(128,64);
    float2 rest = (uv - float2(0.5,1)) * float2(446,182);
    float t = motion.x, wake = motion.y;
    float cheek = dome(rest + float2(0,85), float2(114,108));
    float muzzle = dome(rest + float2(-8,64), float2(74,55));
    float nose = dome(rest + float2(-9,83), float2(26,23));
    float3 p = float3(rest, 61 * cheek + 26 * muzzle + 16 * nose);
    float side = sign(rest.x);
    float ear = smoothstep(79.0,118.0,abs(rest.x)) * smoothstep(0.14,0.56,uv.y);

    // A curious tilt, a short sniff, then settle. Delay the loose ears by
    // about two frames and give one ear a flick as the puppy looks up.
    float tilt = tanh(1.8 * sin(t + 0.52));
    float lag = tanh(1.8 * sin(t + 0.30));
    float sniff = pow(saturate(cos(t - 2.75)), 8.0);
    float roll = 0.145 * mix(tilt, lag, ear);
    float yaw = 0.092 * sin(t + 0.95);
    float pitch = 0.044 * cos(2 * t) + sniff * (0.064 * sin(9 * t) - 0.055);
    float flick = pow(saturate(cos(t - 0.97 - 0.14 * side)), 22.0);
    p.xy += float2(side * 6, -11) * flick * ear;
    p.y += 68;
    p.xz = rotatePair(p.xz, -yaw);
    p.yz = rotatePair(p.yz, pitch);
    p.xy = rotatePair(p.xy, roll);
    p.y -= 68 + 3 * sin(2 * t) + 5 * sin(M_PI_F * wake);

    // The chest and paws stay on the ledge. Fade the neck rotation into
    // the fur near their contact points instead of moving the entire cutout.
    float paw = smoothstep(106.0,145.0,abs(rest.x)) * smoothstep(0.39,0.70,uv.y);
    float head = (1 - paw) * smoothstep(2.0,62.0,-rest.y);
    float2 screen = mix(rest, p.xy, head);
    return {float4(screen.x / 256, -1 - screen.y / 128, 0, 1), uv};
}

fragment float4 fur(Vertex in [[stage_in]], texture2d<float> coat [[texture(0)]],
                    constant float4 &motion [[buffer(0)]]) {
    constexpr sampler silk(filter::linear, mip_filter::linear, address::clamp_to_edge);
    float4 base = coat.sample(silk, in.uv);
    // Each upper lid follows its own arc down to the edge of the muzzle.
    // Sample the fur above the eye, leaving a dark lash line when closed.
    float2 px = in.uv * float2(1962,801);
    bool left = px.x < 980;
    float2 eye = left ? float2(814,317) : float2(1207,353);
    float2 d = px - eye;
    float u = d.x / 63;
    float v = d.y - d.x * (left ? -0.27 : 0.51);
    float lash = mix(-33.0 + 26 * u*u, 20.0 - 5 * u*u, motion.z);
    float cover = (1 - smoothstep(0.70,1.08,abs(u))) * smoothstep(-50.0,-25.0,v)
                * (1 - smoothstep(lash - 3, lash + 4, v)) * smoothstep(0.0,0.4,motion.z);
    float2 lidUV = in.uv - float2(0, 0.066 * motion.z);
    float4 lid = coat.sample(silk, lidUV);
    lid.rgb *= 1 - 0.6 * smoothstep(lash - 11, lash, v);
    float4 pixel = mix(base, lid, cover);
    return float4(pixel.rgb * pixel.a, pixel.a);
}
