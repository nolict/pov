"""Draws the eight profile mascots as SVG masters and Android vectors. Order matches the eight profile colours."""
import os
INK="#17305F"; WHITE="#FFFFFF"; CREAM="#FFF4DF"
def f(c,d): return ("fill",c,0,d)
def s(c,w,d): return ("stroke",c,w,d)
def o(c,x,y,rx,ry=None):
    ry=ry or rx; return f(c,f"M{x-rx},{y}A{rx},{ry} 0 1,1 {x+rx},{y}A{rx},{ry} 0 1,1 {x-rx},{y}Z")
def eyes(x1,x2,y,r,dx,dy): return [p for x in (x1,x2) for p in (o(WHITE,x,y,r), o(INK,x+dx,y+dy,round(r*.56,1)))]
B="#2C63C8"; G="#3F8F5A"; P="#6B4A8E"; R="#D4483E"; O="#E27C30"; K="#F09AB8"; T="#1F7F78"; S="#44566A"
M={
"whale":("#C9E0EF",[
  s(WHITE,13,"M128,84V54C128,30 98,26 92,48"),s(WHITE,13,"M128,54C128,30 158,26 164,48"),
  f(B,"M24,256V176C24,112 72,80 128,80C184,80 232,112 232,176V256Z"),
  f("#A9C8F0","M52,256C52,214 86,196 128,196C170,196 204,214 204,256Z"),
  s(B,7,"M104,222V256M128,218V256M152,222V256"),*eyes(80,176,152,22,5,-4)]),
"frog":("#F5DE97",[
  o(G,78,96,42),o(G,178,96,42),f(G,"M28,256V178C28,128 72,104 128,104C184,104 228,128 228,178V256Z"),
  *eyes(78,178,94,28,-7,4),s(INK,9,"M72,170C96,198 160,198 184,170"),o("#8CC48F",54,186,13),o("#8CC48F",202,186,13)]),
"owl":("#F4CDB9",[
  f(P,"M40,46C66,68 98,70 128,70C158,70 190,68 216,46C222,82 218,120 218,256H38C38,120 34,82 40,46Z"),
  o("#C9B2DC",86,126,43),o("#C9B2DC",170,126,43),*eyes(86,170,126,29,0,-8),
  f("#F2B040","M112,146H144L128,176Z"),s("#C9B2DC",8,"M80,204L94,218L108,204M114,204L128,218L142,204M148,204L162,218L176,204M97,234L111,248L125,234M131,234L145,248L159,234")]),
"crab":("#BFDED6",[
  s(R,20,"M62,200C34,190 30,168 36,144M194,200C222,190 226,168 220,144"),
  f(R,"M10,112A34,34 0 0,1 30,80L42,108L58,82A34,34 0 1,1 10,112Z"),f(R,"M246,112A34,34 0 0,0 226,80L214,108L198,82A34,34 0 1,0 246,112Z"),
  s(R,16,"M105,160V104M151,160V104"),f(R,"M40,214C40,168 80,146 128,146C176,146 216,168 216,214C216,232 210,246 202,256H54C46,246 40,232 40,214Z"),
  *eyes(105,151,98,21,5,4),s(INK,9,"M108,200C116,212 140,212 148,200"),o("#F08A78",74,204,12),o("#F08A78",182,204,12)]),
"fox":("#CFE2C3",[
  f("#B95C1C","M54,256C54,214 90,200 128,200C166,200 202,214 202,256Z"),
  f(O,"M36,42C36,32 46,28 54,34L106,76H150L202,34C210,28 220,32 220,42V138C220,192 172,232 128,232C84,232 36,192 36,138Z"),
  f("#8A3F12","M54,62L84,86L54,108ZM202,62L172,86L202,108Z"),
  f(CREAM,"M36,144C84,142 114,162 128,196C142,162 172,142 220,144C218,194 172,232 128,232C84,232 38,194 36,144Z"),
  *eyes(88,168,130,21,-5,-3),f(INK,"M112,200C112,192 144,192 144,200C144,210 134,218 128,218C122,218 112,210 112,200Z")]),
"axolotl":("#B9D9E6",[
  s("#C8527C",17,"M66,132L30,84M58,152L16,140M62,176L22,196M190,132L226,84M198,152L240,140M194,176L234,196"),
  f("#E07FA2","M76,256C76,220 100,206 128,206C156,206 180,220 180,256Z"),
  f(K,"M128,90C182,90 212,120 212,158C212,200 174,218 128,218C82,218 44,200 44,158C44,120 74,90 128,90Z"),
  *eyes(80,176,148,18,4,4),s(INK,8,"M106,172C114,186 142,186 150,172"),o("#F6BFD0",68,180,12),o("#F6BFD0",188,180,12)]),
"octopus":("#F6CBC2",[
  s(T,30,"M70,170V212C70,238 46,242 34,226M108,180V262M148,180V262M186,170V212C186,238 210,242 222,226"),
  f(T,"M128,38C182,38 210,76 210,122C210,164 200,196 128,196C56,196 46,164 46,122C46,76 74,38 128,38Z"),
  o("#5DB0A6",98,68,11),o("#5DB0A6",126,60,6),*eyes(94,162,126,25,-6,-5),o(INK,128,168,9),
  o("#5DB0A6",108,216,6),o("#5DB0A6",108,238,6),o("#5DB0A6",148,216,6),o("#5DB0A6",148,238,6)]),
"penguin":("#F6E3B4",[
  f(S,"M128,40C184,40 212,82 212,136V256H44V136C44,82 72,40 128,40Z"),
  f(WHITE,"M128,112C138,88 184,84 188,124C190,150 176,166 170,176C188,196 192,226 192,256H64C64,226 68,196 86,176C80,166 66,150 68,124C72,84 118,88 128,112Z"),
  o(INK,98,126,12),o(INK,158,126,12),f("#F0953A","M106,146C106,138 150,138 150,146C150,158 136,168 128,168C120,168 106,158 106,146Z"),
  o("#F6C0AE",84,152,9),o("#F6C0AE",172,152,9)]),
}
if __name__=="__main__":
    here=os.path.dirname(os.path.abspath(__file__))
    for i,(n,(bg,ps)) in enumerate(M.items(),1):
        b=f'<rect width="256" height="256" fill="{bg}"/>\n'+"\n".join(f'<path fill="{c}" d="{d}"/>' if k=="fill" else f'<path fill="none" stroke="{c}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round" d="{d}"/>' for k,c,w,d in ps)
        open(f"{here}/{i}-{n}.svg","w").write(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256">\n<title>{n}</title>\n{b}\n</svg>\n')
        a=f'    <path\n        android:fillColor="{bg}"\n        android:pathData="M0,0h256v256h-256z" />\n'
        for k,c,w,d in ps:
            attrs=[f'fillColor="{c}"'] if k=="fill" else [f'strokeColor="{c}"',f'strokeWidth="{w}"','strokeLineCap="round"','strokeLineJoin="round"']
            a+="    <path\n"+"".join(f"        android:{x}\n" for x in attrs)+f'        android:pathData="{d}" />\n'
        open(f"{here}/../../app/src/main/res/drawable/mascot_{n}.xml","w").write(f'''<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="128dp"
    android:height="128dp"
    android:viewportWidth="256"
    android:viewportHeight="256">
{a}</vector>
''')
