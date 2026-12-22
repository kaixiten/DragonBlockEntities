#version 120
uniform sampler2D flowMap;
uniform float seconds;
uniform float power;
uniform float focus;
varying vec2 point;

// Heights and widths are in units of one plume height. The foot stays
// anchored while the upper fire leans and folds with the rising current.
void main() {
    float y = point.y;
    float t = seconds;
    float crown = smoothstep(0.25, 1.0, y);
    float lean = 0.055*sin(t*3.2-3.5*y) + 0.037*sin(t*5.3-6.3*y);
    float x = point.x - lean*crown;
    vec2 p = vec2(x, y);
    vec2 rising = vec2(0.0,t);
    float swell = texture2D(flowMap,p*vec2(.63,.58)-rising*.205).r-.5;
    float sweep = texture2D(flowMap,p*vec2(.46,.73)-rising*.326+vec2(.27,.11)).g-.5;
    vec2 rolling = p + vec2(.116*swell+.041*sweep, .053*swell);
    float curl = texture2D(flowMap,rolling*vec2(.84,1.09)-rising*.49).g-.5;
    float flicker = texture2D(flowMap,rolling*vec2(.96,1.68)-rising*.79+.078*curl).b-.5;
    float detail = texture2D(flowMap,rolling*vec2(1.48,2.26)-rising*1.25+.028*flicker).a-.5;
    float grain = .063*curl+.029*flicker+.014*detail;

    // A broad lower mantle rolls inward above the shoulders. Use a rounded
    // cap so that the top can tilt without producing a flat or clipped edge.
    float r = abs(x);
    float h = .930 + .033*sin(3.6*t) + .026*sin(6.2*t+1.1) + .060*swell;
    float cap = h-y - 1.78*x*x;
    float width = .373 - .153*crown + .021*sin(y*7.2+.72*sin(t*3.2));
    width -= .096*(1.0-smoothstep(.0,.22,y));
    float hot = min(width-r+.111*swell+.051*sweep, cap+.068) + .94*grain;
    float foot = y-.018+.026*curl+.036*sweep+.024*flicker;
    hot -= .045*(1.0-smoothstep(.0,.14,y));
    float gold = smoothstep(-.063,.068,hot);
    float ivory = smoothstep(.050,.174,hot+.046*sweep+.018*curl);
    vec3 flame = mix(vec3(.84,.005,.086),vec3(1.0,.807,.193),gold);
    flame = mix(flame,vec3(1.0,.948,.715),ivory);
    flame += (vec3(1.0,.99,.814)-flame)*ivory*(1.0-smoothstep(.12,.58,y));
    flame += vec3(.0,.048,.079)*(curl+swell)*gold;

    // Outward shear stretches the crimson layer into broken horizontal
    // tongues. Don't let this faster flow punch holes through the core.
    vec2 rimUV = vec2(.72*x-sign(x)*.125*t,1.58*y-.92*t);
    float tongue = texture2D(flowMap,rimUV+vec2(.08*swell,.072*curl)).g-.5;
    float shred = texture2D(flowMap,1.63*rimUV+.053*tongue+.063*sweep).b-.5;
    float side = .509+.062*sin(3.9*y+.44)-.156*crown;
    side -= .225*(1.0-smoothstep(.0,.235,y));
    float drift = texture2D(flowMap,vec2(x*.52,.77*y-.33*t)+.047*swell).r-.5;
    float edge = min(side-r+.174*swell+.118*sweep+.212*drift, cap+.09);
    float spread = .225*tongue+.136*shred+.076*flicker+.031*detail;
    float d = max(hot+.026, edge+spread) + .025*focus;
    float boundary = min(d,foot+.026*tongue);
    float aa = clamp(fwidth(boundary),.003,.025);
    float body = smoothstep(-aa-.007,aa+.005,boundary);
    float vapor = smoothstep(-.16,.083,min(edge+.38*spread,foot*1.9));
    float bloom = smoothstep(-.32,.1,min(edge,foot));
    float opacity = max(body,.47*vapor+.29*bloom);
    float light = smoothstep(-.23,.025,hot);
    flame *= mix(.75,1.0,max(light,body*(.74+.54*tongue+.30*curl)));
    flame += vec3(.08,.016,.008)*focus*gold;
    opacity *= smoothstep(-.025,.052,y)*(1.0-smoothstep(1.06,1.18,y));
    opacity *= 1.0-smoothstep(.85,.985,abs(point.x));
    gl_FragColor = vec4(flame,opacity*power);
}
