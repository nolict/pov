"""Draws the eight obsidian mascots as SVG masters and Android vectors. Order matches the eight profile colours.

Same language as the Pov logo: bevelled facets lit from the top left around a dark core, which is the face here."""
import glob, math, os
WHITE="#FFFFFF"
def poly(c,pts): return ("fill",c,0,"M"+" L".join(f"{round(x,1):g},{round(y,1):g}" for x,y in pts)+"Z")
def line(c,w,d): return ("stroke",c,w,d)
def dot(c,x,y,r): return ("fill",c,0,f"M{x-r:g},{y:g}A{r},{r} 0 1,1 {x+r:g},{y:g}A{r},{r} 0 1,1 {x-r:g},{y:g}Z")
def scale(pts,k,cx,cy): return [(cx+(x-cx)*k,cy+(y-cy)*k) for x,y in pts]
def tone(a,b):
    """Which of the four facet tones an edge gets; the outline runs clockwise."""
    dx,dy=b[0]-a[0],b[1]-a[1]; lit=(dx*.97-dy*.25)/math.hypot(dx,dy)
    return 0 if lit>.85 else 1 if lit>.5 else 2 if lit>-.5 else 3
def gloss(pts,cx,cy):
    """The part of the core above a slanted line: the glassy sheen of obsidian."""
    side=lambda p:(p[0]-cx)*.8+(p[1]-cy)+14
    out=[]
    for a,b in zip(pts,pts[1:]+pts[:1]):
        if side(a)<=0: out.append(a)
        if side(a)*side(b)<0:
            t=side(a)/(side(a)-side(b)); out.append((a[0]+(b[0]-a[0])*t,a[1]+(b[1]-a[1])*t))
    return out
def stone(c,pts,k,cx,cy):
    core=scale(pts,k,cx,cy); under=scale(pts,k-.04,cx,cy); n=len(pts); facets=[]
    # Neighbours of one tone become one shape, and all reach under the core, so no hairlines show.
    for i in range(n):
        j=(i+1)%n; t=tone(pts[i],pts[j])
        if facets and facets[-1][0]==t: facets[-1][1].append(j)
        else: facets.append((t,[i,j]))
    return [poly(c[t],[pts[i] for i in e]+[under[i] for i in reversed(e)]) for t,e in facets]+[poly(c[4],core),poly(c[5],gloss(core,cx,cy))]
def shard(c,left,tip,right,foot): return [poly(c[1],[left,tip,foot]),poly(c[2],[tip,right,foot])]
def eyes(c,x,y,r,dx=0,dy=0): return [p for s in (-1,1) for p in (dot(WHITE,128+s*x,y,r),dot(c[4],128+s*x+dx,y+dy,round(r*.58,1)))]
def smile(c,y,w,h): return [line(c[0],7,f"M{128-w},{y}Q128,{y+h} {128+w},{y}")]
def hexagon(cx,cy,r,w=.866): return [(cx,cy-r),(cx+r*w,cy-r/2),(cx+r*w,cy+r/2),(cx,cy+r),(cx-r*w,cy+r/2),(cx-r*w,cy-r/2)]

# lightest, light, mid, dark facets, core, sheen, background
BLUE=("#C4DDFF","#7DB2FF","#2F6FD6","#1A438F","#0A1E40","#16325F","#E6F0FF")
GREEN=("#CDF3C9","#84D68A","#349150","#1C5C38","#08291A","#133F2A","#EAF8E6")
PURPLE=("#E4D0FF","#B78BF5","#7A45C2","#4A2682","#1F0F3B","#341D5A","#F3EBFF")
RED=("#FFD0C9","#FF8A7E","#CF3A38","#8A1F28","#350B12","#54161F","#FFECE8")
ORANGE=("#FFE0B0","#FFB057","#D96A1C","#8F3F0E","#361706","#55280F","#FFF3E0")
PINK=("#FFD6E8","#FF97C3","#D2498A","#8C2459","#380C24","#581A3B","#FFEDF5")
TEAL=("#BDF4E6","#5ED9C2","#0E9A8C","#075E63","#062E35","#0E444A","#EAFBF7")
SLATE=("#E3EBF1","#AEBFCC","#647A8B","#3B4C5A","#131C24","#25333F","#EFF3F6")
M={
"blue":(BLUE,  # a cut gem
  stone(BLUE,[(78,62),(178,62),(224,118),(128,232),(32,118)],.7,128,132)+eyes(BLUE,25,124,18,4,-3)+smile(BLUE,157,12,12)),
"green":(GREEN,  # a wide boulder with a pebble on top
  stone(GREEN,[(112,54),(144,48),(164,66),(152,88),(110,88),(98,72)],.5,130,70)+
  stone(GREEN,[(84,84),(168,80),(218,116),(236,178),(204,224),(52,224),(20,180),(40,118)],.74,128,156)+eyes(GREEN,36,146,20,-5,2)+smile(GREEN,180,24,18)),
"purple":(PURPLE,  # a tall crystal between two small ones
  shard(PURPLE,(28,226),(48,124),(92,226),(62,232))+shard(PURPLE,(164,226),(210,140),(230,226),(196,232))+
  stone(PURPLE,[(116,24),(172,66),(186,196),(150,234),(104,234),(70,196),(78,70)],.72,128,142)+eyes(PURPLE,21,122,17,0,-5)+[dot(PURPLE[0],128,160,7)]),
"red":(RED,  # two raised shards
  shard(RED,(44,140),(22,44),(84,112),(62,140))+shard(RED,(172,112),(234,44),(212,140),(194,140))+
  stone(RED,[(94,90),(162,90),(216,136),(208,196),(166,228),(90,228),(48,196),(40,136)],.74,128,160)+eyes(RED,29,152,19,4,4)+smile(RED,184,15,14)),
"orange":(ORANGE,  # pointed ears
  shard(ORANGE,(46,118),(50,28),(118,84),(80,118))+shard(ORANGE,(138,84),(206,28),(210,118),(176,118))+
  stone(ORANGE,[(92,78),(164,78),(216,112),(204,172),(128,230),(52,172),(40,112)],.74,128,142)+eyes(ORANGE,31,132,19,-5,-3)+[poly(ORANGE[1],[(116,164),(140,164),(128,178)])]),
"pink":(PINK,  # shards fanned out on both sides
  shard(PINK,(82,112),(38,52),(110,84),(100,110))+shard(PINK,(60,150),(8,118),(76,122),(84,146))+shard(PINK,(76,188),(16,196),(62,158),(90,170))+
  shard(PINK,(146,84),(218,52),(174,112),(156,110))+shard(PINK,(180,122),(248,118),(196,150),(172,146))+shard(PINK,(194,158),(240,196),(180,188),(166,170))+
  stone(PINK,[(128,72),(180,92),(204,144),(182,196),(128,218),(74,196),(52,144),(76,92)],.76,128,145)+eyes(PINK,27,138,18,4,3)+smile(PINK,168,14,14)),
"teal":(TEAL,  # the Pov logo itself
  stone(TEAL,hexagon(128,132,106),.7,128,132)+eyes(TEAL,28,124,20,-4,-4)+smile(TEAL,160,14,14)),
"slate":(SLATE,  # snowflake obsidian
  stone(SLATE,[(92,40),(164,40),(214,90),(214,182),(164,230),(92,230),(42,182),(42,90)],.76,128,135)+
  [line(SLATE[1],5,f"M{x-a:g},{y-b:g}L{x+a:g},{y+b:g}") for x,y,r in ((92,88,11),(164,186,12)) for a,b in ((r,0),(r/2,r*.87),(r/2,-r*.87))]+
  eyes(SLATE,28,132,19,0,0)+smile(SLATE,166,10,0)),
}
if __name__=="__main__":
    here=os.path.dirname(os.path.abspath(__file__)); res=f"{here}/../../app/src/main/res/drawable"
    for old in glob.glob(f"{here}/[1-8]-*.svg")+glob.glob(f"{res}/mascot_*.xml"): os.remove(old)
    for i,(n,(c,ps)) in enumerate(M.items(),1):
        bg=c[6]
        b=f'<rect width="256" height="256" fill="{bg}"/>\n'+"\n".join(f'<path fill="{c}" d="{d}"/>' if k=="fill" else f'<path fill="none" stroke="{c}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round" d="{d}"/>' for k,c,w,d in ps)
        open(f"{here}/{i}-{n}.svg","w").write(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256">\n<title>{n}</title>\n{b}\n</svg>\n')
        a=f'    <path\n        android:fillColor="{bg}"\n        android:pathData="M0,0h256v256h-256z" />\n'
        for k,c,w,d in ps:
            attrs=[f'fillColor="{c}"'] if k=="fill" else [f'strokeColor="{c}"',f'strokeWidth="{w}"','strokeLineCap="round"','strokeLineJoin="round"']
            a+="    <path\n"+"".join(f"        android:{x}\n" for x in attrs)+f'        android:pathData="{d}" />\n'
        open(f"{res}/mascot_{n}.xml","w").write(f'''<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="128dp"
    android:height="128dp"
    android:viewportWidth="256"
    android:viewportHeight="256">
{a}</vector>
''')
