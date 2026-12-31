#version 150

// Reheat plume, ray-marched in the nozzle's own frame (+Z = aft, blocks): no visible geometry, only the box that
// bounds the march. Same pass: heat shimmer of what is behind, and the glow of the hot nozzle walls.

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform mat4 ProjMat;
uniform mat4 InvProj;
uniform mat4 Local;
uniform mat4 InvLocal;
uniform vec4 Nozzle; // exit plane z, inner radius, flame length, reheat 0..1
uniform float Throat; // inner radius of the metal, for its glow
uniform float Heat;   // shimmer of the dry engine 0..1
uniform float Time;  // ticks

in vec3 localPos;
out vec4 fragColor;

const int STEPS = 56;

float hash(vec3 p) {
    p = fract(p * 0.3183099 + 0.1);
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}

float noise(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + vec3(1, 0, 0)), f.x), mix(hash(i + vec3(0, 1, 0)), hash(i + vec3(1, 1, 0)), f.x), f.y),
               mix(mix(hash(i + vec3(0, 0, 1)), hash(i + vec3(1, 0, 1)), f.x), mix(hash(i + vec3(0, 1, 1)), hash(i + vec3(1, 1, 1)), f.x), f.y), f.z);
}

// Distance along the ray (local units) of what the depth buffer holds at uv.
float sceneDistance(vec2 uv, vec3 ro) {
    vec4 view = InvProj * vec4(vec3(uv, texture(DepthSampler, uv).r) * 2.0 - 1.0, 1.0);
    return length((InvLocal * vec4(view.xyz / view.w, 1.0)).xyz - ro);
}

void main() {
    float z0 = Nozzle.x, R = Nozzle.y, len = Nozzle.z, reheat = Nozzle.w;
    float lit = smoothstep(0.0, 0.2, reheat);
    float hot_gas = max(lit, 0.7 * Heat);
    float full = clamp((reheat - 0.2) / 0.8, 0.0, 1.0);

    vec3 ro = (InvLocal * vec4(0.0, 0.0, 0.0, 1.0)).xyz;
    vec3 toFrag = localPos - ro;
    float fragT = length(toFrag);
    vec3 rd = toFrag / fragT;

    vec3 boxMin = vec3(-2.2 * R, -2.2 * R, z0 - 0.15);
    vec3 boxMax = vec3(2.2 * R, 2.2 * R, z0 + len * 1.8);
    vec3 a = (boxMin - ro) / rd, b = (boxMax - ro) / rd;
    vec3 near = min(a, b), far = max(a, b);
    float tEnter = max(max(near.x, near.y), max(near.z, 0.0));
    float tExit = min(min(far.x, far.y), far.z);
    // one shading per ray: the face it leaves by (which also works from inside the box)
    if (abs(fragT - tExit) > 0.01 + 0.0005 * fragT) discard;

    vec2 size = vec2(textureSize(SceneSampler, 0));
    vec2 uv = gl_FragCoord.xy / size;
    float sceneT = sceneDistance(uv, ro);
    float tEnd = min(tExit, sceneT);

    vec3 glow = vec3(0.0);
    float opacity = 0.0;
    float haze = 0.0;
    vec2 wobble = vec2(0.0);
    if (tEnd > tEnter) {
        float dt = (tEnd - tEnter) / float(STEPS);
        float t = tEnter + dt * fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453);
        for (int i = 0; i < STEPS; i++, t += dt) {
            vec3 p = ro + rd * t;
            float z = p.z - z0;
            float r = length(p.xy);
            float s = z / len;

            // hot gas, much longer and wider than the visible flame
            float hs = z / (len * 1.8);
            float hr = R * (1.0 + 1.1 * clamp(hs, 0.0, 1.0));
            if (z > 0.0 && r < hr) {
                float n1 = noise(vec3(p.xy * 4.0 / R * 0.5, z * 2.6 - Time * 2.3));
                float n2 = noise(vec3(p.yx * 4.0 / R * 0.5 + 7.3, z * 2.6 - Time * 2.3));
                float h = (1.0 - r / hr) * (1.0 - hs) * smoothstep(0.0, 0.3, z) * dt;
                wobble += (vec2(n1, n2) - 0.5) * h;
                haze += h;
            }

            if (s >= 1.0 || z < -0.15) continue;

            // turbulent mixing grows downstream; the root stays steady
            float turb = noise(vec3(p.xy * 3.0 / R, z * 3.5 - Time * 2.8));
            float big = noise(vec3(p.xy / R, z * 1.3 - Time * 1.4));
            float mixing = smoothstep(0.1, 0.8, s);
            float radius = R * (0.96 - 0.5 * s * s) * (1.0 + (big - 0.5) * 0.5 * mixing);
            float q = r / radius;
            if (q > 1.35) continue;

            float fade = pow(1.0 - clamp(s, 0.0, 1.0), 0.9) * smoothstep(-0.15, 0.05, z) * (1.0 - 0.65 * mixing * (1.0 - turb));

            // Mach disks: one every ~1.5 nozzle radii, each fainter, gone after a few
            float cell = z / (R * (1.55 + 0.35 * full)) - 0.55;
            float d = fract(cell + 0.5) - 0.5;
            float ring = step(-0.5, cell) * exp(-floor(cell + 0.5) * 0.38);
            float disk = exp(-d * d * 90.0) * exp(-q * q * 4.5) * ring;              // thin bright Mach disk
            float dq = (q - (0.68 - 1.2 * abs(d))) * 4.5;        // never pow() a negative: NaN, drawn black
            float diamond = exp(-dq * dq) * ring; // oblique shocks around it

            float body = smoothstep(1.05, 0.45, q) * fade;
            float sq = (q - 0.98) * 6.0;
            float sheath = exp(-sq * sq) * fade;

            vec3 hot = mix(vec3(1.0, 0.55, 0.24), vec3(1.0, 0.27, 0.11), smoothstep(0.0, 0.6, s));
            hot = mix(vec3(0.55, 0.32, 0.75), hot, 0.35 + 0.65 * full); // min reheat burns mostly blue-violet
            float gap = 1.0 - 0.45 * min(ring, 1.0) * smoothstep(0.15, 0.45, abs(d)); // darker between the disks
            vec3 emit = hot * body * gap * (0.7 + 1.35 * full)
                      + vec3(0.18, 0.3, 1.0) * sheath * (1.0 - 0.45 * s) * 0.9
                      + mix(vec3(0.7, 0.55, 1.0), vec3(1.0, 0.62, 0.3), full) * (disk * 7.0 + diamond * 1.0) * fade;
            float k = dt / R * lit;
            glow += emit * k * 0.62;
            opacity += (body * 0.6 + sheath * 0.15) * k;
        }
    }
    opacity = (1.0 - exp(-opacity)) * (0.45 + 0.3 * full);
    // soft roll-off on the brightest channel, so the hot core stays orange instead of clipping to white
    float peak = max(max(glow.r, glow.g), max(glow.b, 0.001));
    glow = mix(glow * (1.0 - exp(-peak * 1.3)) / peak, 1.0 - exp(-glow), 0.25);

    // shimmer: fades with distance so a far jet does not smear the whole sky
    float shimmer = clamp(haze / R * 2.0, 0.0, 1.0) * hot_gas;
    vec2 offset = wobble / R * hot_gas * vec2(size.y / size.x, 1.0) * 0.09 / max(1.0, tEnter * 0.25);
    vec2 bent = clamp(uv + offset, vec2(0.001), vec2(0.999));
    if (sceneDistance(bent, ro) < tEnter) bent = uv; // never drag the foreground into the shimmer
    vec3 behind = texture(SceneSampler, bent).rgb;

    // hot metal: whatever surface lies inside the nozzle glows, deeper is hotter
    vec3 hit = ro + rd * sceneT;
    float hitR = length(hit.xy);
    float depthIn = z0 - hit.z;
    if (hitR < Throat * 1.08 && depthIn > -0.06 && depthIn < 1.0) {
        float core = smoothstep(-0.06, 0.3, depthIn);
        float heat = lit * (0.55 + 0.45 * full) * smoothstep(Throat * 1.08, Throat * 0.9, hitR);
        heat *= 0.93 + 0.07 * sin(Time * 1.7 + hit.x * 23.0 + hit.y * 31.0);
        vec3 metal = mix(vec3(0.75, 0.07, 0.02), vec3(1.0, 0.45, 0.12), core * (1.0 - 0.5 * hitR / Throat));
        float lum = dot(behind, vec3(0.3, 0.59, 0.11));
        behind = mix(behind, metal * (0.45 + 0.9 * sqrt(lum)), heat * (0.45 + 0.55 * core));
        shimmer = max(shimmer, heat);
    }

    float alpha = max(shimmer, opacity);
    if (alpha < 0.002 && glow.r + glow.g + glow.b < 0.006) discard;
    // premultiplied: the shimmering background replaces what is there, the flame veils it, then adds its light
    fragColor = vec4(behind * max(alpha - opacity, 0.0) + glow, alpha);
}
