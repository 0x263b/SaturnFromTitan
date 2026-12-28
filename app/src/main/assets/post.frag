#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// Last step: turns the finished picture into something closer to a painting: soft dabs of color under an even grain.
uniform vec2  u_screen;   // output size in pixels
uniform float u_soft;     // 0 = untouched, 1 = broad dabs of paint
uniform float u_grain;    // 0 = clean, 1 = strong noise
uniform sampler2D u_pic;
uniform sampler2D u_noise; // grain.png, tiled and fixed to the screen

vec4 dab(vec2 uv, vec2 a, vec2 b){
  // Mean colour of one corner of the brush, and how much it varies.
  vec3 c0 = texture2D(u_pic, uv + a * 0.5).rgb;
  vec3 c1 = texture2D(u_pic, uv + a * 1.75).rgb;
  vec3 c2 = texture2D(u_pic, uv + vec2(a.x * 1.75, a.y * 0.5) + b).rgb;
  vec3 c3 = texture2D(u_pic, uv + vec2(a.x * 0.5, a.y * 1.75) - b).rgb;
  vec3 m = (c0 + c1 + c2 + c3) * 0.25;
  vec3 v = (c0 * c0 + c1 * c1 + c2 * c2 + c3 * c3) * 0.25 - m * m;
  return vec4(m, max(v.r + v.g + v.b, 0.0));
}

void main(){
  vec2 uv = gl_FragCoord.xy / u_screen;
  float unit = min(u_screen.x, u_screen.y) / 1080.0;
  vec3 pic = texture2D(u_pic, uv).rgb;
  vec3 c = pic;

  if (u_soft > 0.005) {
    vec2 r = (0.6 + 3.4 * u_soft) * unit / u_screen;
    // The calmest corner wins, so colour smooths out while outlines stay put.
    vec4 q0 = dab(uv, r, vec2(0.0)), q1 = dab(uv, vec2(-r.x, r.y), vec2(0.0));
    vec4 q2 = dab(uv, -r, vec2(0.0)), q3 = dab(uv, vec2(r.x, -r.y), vec2(0.0));
    vec4 w = 1.0 / (0.0006 + vec4(q0.a, q1.a, q2.a, q3.a));
    w *= w;
    c = (q0.rgb * w.x + q1.rgb * w.y + q2.rgb * w.z + q3.rgb * w.w) / (w.x + w.y + w.z + w.w);
    c = mix(pic, c, min(1.0, u_soft * 6.0));
    c += max(pic - c, 0.0) * 0.45;               // keep the stars and brightest glints
  }

  float grain = u_grain * (0.25 + 0.60 * u_grain); // gentle through the lower half of the slider
  if (grain > 0.002) {
    float n = texture2D(u_noise, gl_FragCoord.xy / (512.0 * unit)).r - 0.5;
    float light = dot(c, vec3(0.30, 0.59, 0.11));
    c *= 1.0 + n * grain * mix(1.25, 0.80, light);
    c += n * grain * 0.080;                    // so the grain also shows in the dark sky
  }
  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
