// Run from project root: java tools/MachineArt.java   (JDK 21+, no dependencies)
// Original 32px pixel art. Geometry is authored in texture pixels and exported at 2:1.
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

class MachineArt {
    static final Path ASSETS = Path.of("spaceindustry-neoforge/src/main/resources/assets/spaceindustry");
    static final String[] IDS = {"burner_core", "smelting_bench", "crop_bed", "biomass_dryer"};
    static final String[] LABELS = {"燃烧炉芯", "冶炼台", "温室苗床", "生物质烘干台"};
    static final Map<String, BufferedImage> tiles = new HashMap<>();
    static final int INK=0x121923, IRON=0x505d6c, STEEL=0x8b9eab, LIGHT=0xd5dfdf, DARK=0x293541;
    static final int[] PAINT = {0xc96234, 0x518794, 0x509672, 0xd7983b};
    static final int[] FIRE = {0x632634,0xc13c23,0xff7223,0xffbd36,0xffef99,0xfff9d1};
    static BufferedImage tile;
    static final Random noise = new Random();

    static int tone(int c, double scale) {
        int rgb = 0;
        for(int i=0; i<24; i+=8)
            rgb |= Math.min(255, (int)(((c>>i)&255)*scale))<<i;
        return rgb;
    }
    static void pixel(int x,int y,int c) {
        tile.setRGB(x,y,0xff000000 | c);
    }
    static void fill(int x,int y,int w,int h,int c) {
        for(int i=x; i<x+w; i++) for(int j=y; j<y+h; j++) pixel(i,j,c);
    }
    static void bevel(int x,int y,int w,int h,int c) {
        fill(x,y,w,h,tone(c,.51));
        fill(x,y,w-1,h-1,tone(c,1.39));
        fill(x+1,y+1,w-2,h-2,c);
    }
    static void start(int c) {
        tile = new BufferedImage(32,32,BufferedImage.TYPE_INT_ARGB);
        fill(0,0,32,32,c);
        noise.setSeed(1942);
    }
    static void save(String name) throws Exception {
        for(int x=0;x<32;x++) for(int y=0;y<32;y++)
            if(tile.getRGB(x,y)!=0) pixel(x,y,tone(tile.getRGB(x,y),.92+.16*noise.nextDouble()));
        Path p = ASSETS.resolve("textures/"+name+".png");
        Files.createDirectories(p.getParent());
        ImageIO.write(tile,"png",p.toFile());
        tiles.put(name.substring(name.indexOf('/')+1),tile);
    }
    static void bolts(int inset) {
        for(int x:new int[]{inset,30-inset}) for(int y:new int[]{inset,30-inset}) {
            fill(x,y,2,2,INK);
            pixel(x,y,LIGHT);
            pixel(x+1,y,STEEL);
        }
    }
    static void solid(String name,int c) throws Exception {
        start(c);
        save("block/"+name);
    }
    static void skin(int id, boolean on, String name) throws Exception {
        int paint = PAINT[id], led = on ? (id==2 ? 0xbaff5b : 0xffd24b) : 0x35454d;
        start(DARK);
        bevel(0,0,32,32,IRON);
        bevel(0,0,32,5,paint);
        bevel(0,27,32,5,DARK);
        for(int x:new int[]{0,27}) {
            bevel(x,5,5,22,IRON);
            bevel(x,6,5,5,paint);
            bevel(x,21,5,5,paint);
        }
        bolts(1);
        bolts(6);
        fill(9,28,14,2,INK);
        for(int x=10;x<23;x+=3) fill(x,28,2,2,led);
        switch(id) {
            case 0 -> {
                // Firebox with a stepped refractory arch and two cast iron bars.
                for(int x=5;x<27;x++) {
                    int d=Math.max(0,Math.abs(2*x-31)/2-5);
                    fill(x,6+d,1,19-d,INK);
                    fill(x,7+d,1,17-d,x%4==0 ? 0x713935 : 0xa65533);
                    fill(x,7+d,1,1,0xe59254);
                    if (x<8 || x>=24) continue;
                    fill(x,10+d,1,12-d,0x221c22);
                    int h = 3+new int[]{0,1,4,3,3,2,4,8,7,4,3,1,4,5,2,0}[x-8];
                    for(int k=0;k<h;k++) pixel(x,21-k,on ? FIRE[Math.min(5,(h-k)*6/h)] :
                            (k<3 ? (noise.nextBoolean()? 0x393338 : 0x4d4141) : 0x221c22));
                }
                for(int x:new int[]{11,19}) bevel(x,9,2,14,DARK);
                bevel(7,22,18,3,0x6c433a);
            }
            case 1 -> {
                bevel(5,9,22,14,STEEL);
                bevel(6,10,20,12,DARK);
                fill(8,12,16,8,INK);
                if(on) for(int y=13;y<20;y++) fill(8,y,16,1,FIRE[Math.min(5,y-13)]);
                bevel(9,18,14,3,on ? 0xffb441:IRON);
                bevel(10,15,12,4,on ? 0xffe28b:STEEL);
                for(int x=10;x<22;x+=3) fill(x,6,2,2,INK);
                for(int x=10;x<22;x++) for(int y=23;y<26;y++)
                    pixel(x,y,(x+y)%6<3?0xffbc3c:INK);
            }
            case 2 -> {
                bevel(0,16,32,4,paint);
                bevel(5,20,22,7,0x956042);
                fill(6,23,20,1,0x654032);
                bevel(11,19,10,8,DARK);
                fill(13,21,6,4,INK);
                fill(14,21,4,2,on?0xa7ed63:0x49bccc);
                fill(15,23,2,1,on?0x60b844:0x3695ab);
                for(int x:new int[]{1,29}) fill(x,17,2,2,LIGHT);
            }
            case 3 -> {
                bevel(6,8,20,16,DARK);
                for(int y=10;y<23;y+=4) {
                    fill(7,y,18,3,INK);
                    if(on) for(int x=8;x<24;x++) fill(x,y+1,1,2,FIRE[noise.nextInt(2,5)]);
                    bevel(6,y-1,20,2,STEEL);
                }
                bevel(10,5,12,3,paint);
                fill(14,6,4,1,led);
            }
        }
        save("block/"+name);

        start(IRON);
        bevel(0,0,32,32,STEEL);
        bevel(1,1,30,30,paint);
        bevel(4,4,24,24,DARK);
        bolts(2);
        if(id==2) {
            for(int x=4;x<28;x++) for(int y=4;y<28;y++)
                pixel(x,y,tone(0x754831,(x%8==0?.52:.81)+noise.nextDouble()*.45));
            for(int x:new int[]{4,26}) fill(x,4,2,24,0x409eaf);
        } else if(id==1) {
            bevel(3,5,26,22,STEEL);
            bevel(5,7,22,18,IRON);
            fill(7,9,18,14,INK);
            if(on) for(int y=10;y<23;y++) for(int x=8;x<24;x++)
                pixel(x,y,FIRE[noise.nextInt(2,5)]);
            for(int y:new int[]{12,18}) bevel(10,y,12,4,on ? 0xffe090 : STEEL);
        } else {
            // Circular exhaust with concentric seals and either a grate or an impeller.
            for(int x=3;x<29;x++) for(int y=3;y<29;y++) {
                double u=x-15.5,v=y-15.5,r=Math.hypot(u,v);
                if(r>12.8) continue;
                int c = r>12 ? INK : r>10 ? (u+v>0?IRON:LIGHT) : INK;
                if(r<9.5 && id==0) {
                    c=on?FIRE[(int)((10-r)*.46)+1]:INK;
                    if(x%5<2) c=x%5==0?STEEL:DARK;
                }
                if(r<9.5 && id==3) {
                    if(on) c=FIRE[2];
                    if(Math.cos(5*Math.atan2(v,u)+r*.37)>.0) c=STEEL;
                    if(r<3.8) c=r<2.6?paint:INK;
                }
                pixel(x,y,c);
            }
        }
        save("block/"+name+"_top");
    }
    static void briquette() throws Exception {
        noise.setSeed(1942);
        tile = new BufferedImage(32,32,BufferedImage.TYPE_INT_ARGB);
        for(int x=2;x<30;x++) {
            int back=4+Math.abs(x-19)/2;
            int front=26-Math.abs(x-12)/2;
            int ridge=Math.min(front,16-Math.abs(x-12)/2);
            for(int y=back;y<=front;y++) {
                int c=y<ridge ? 0xe5b863 : x<=12?0xab6b39:0x714127;
                if(y==ridge || x==12 && y>ridge) c=0xf5cc73;
                if(noise.nextInt(5)==0) c=tone(c,noise.nextBoolean()?.68:1.27);
                int t=x<=12 && y>=ridge ? -20 : (y<ridge ? 2*(y-10)+x-12 : 2*(ridge-10)+x-12);
                if(t>=3 && t<=8) c=y<ridge?0x74934f:0x466144;
                if(x==2||x==29||y==front||y==back) c=0x2e2324;
                pixel(x,y,c);
            }
        }
        save("item/biomass_briquette");
    }
    // The game derives UV coordinates from block-space position. Keep this in
    // sync with the preview's south, east and top projections.
    record Box(int x,int y,int z,int X,int Y,int Z,String side,String top) {
        String json() {
            StringJoiner f=new StringJoiner(", ");
            for (String face : "up down north south east west".split(" ")) {
                String material=switch(face) { case "up"->top; case "down"->"frame"; default->side; };
                f.add("\""+face+"\": {\"texture\": \"#"+material+"\"}");
            }
            return "{\"from\": "+point(x,y,z)+", \"to\": "+point(X,Y,Z)+", \"faces\": {"+f+"}}";
        }
    }
    static String point(int x,int y,int z) {
        return "["+x/2.0+", "+y/2.0+", "+z/2.0+"]";
    }
    static void json(String file,String body) throws Exception {
        Files.writeString(ASSETS.resolve(file+".json"),body+"\n");
    }
    static java.util.List<Box> machine(int id,boolean on) throws Exception {
        String key=IDS[id], name=key+(on?"_active":"");
        skin(id,on,name);
        int h=id==2?16:30;
        var boxes=new ArrayList<Box>();
        boxes.add(new Box(0,0,0,32,5,32,"side","frame"));
        boxes.add(new Box(2,5,2,30,h-4,30,"side","frame"));
        for(int x:new int[]{0,27}) for(int z:new int[]{0,27})
            boxes.add(new Box(x,5,z,x+5,h-4,z+5,"side","frame"));
        boxes.add(new Box(0,h-4,0,32,h,32,"side","top"));
        if(id==2 && on) {
            for(int x:new int[]{8,16,24}) for(int z:new int[]{8,16,24}) {
                int y=23+(x*5+z*7)%6;
                boxes.add(new Box(x-1,16,z-1,x+1,y,z+1,"stem","leaf"));
                int sign=x==16?-1:1;
                boxes.add(new Box(x-4,y-4,z+sign-1,x-1,y-1,z+sign+1,"leaf","tip"));
                boxes.add(new Box(x+1,y-2,z-sign-1,x+4,y+1,z-sign+1,"leaf","tip"));
            }
        } else if(id==1) {
            for(int x:new int[]{0,27}) boxes.add(new Box(x,h,0,x+5,32,32,"frame","top"));
        } else if(id!=2) {
            boxes.add(new Box(4,h,4,28,32,28,"frame","top"));
        }
        String bindings="\"side\": \"spaceindustry:block/"+name+"\",\n    \"top\": \"spaceindustry:block/"+name+"_top\"";
        if(on && id!=2) {
            json("models/block/"+name,"{\n  \"parent\": \"spaceindustry:block/"+key+"\",\n  \"textures\": {\n    "+bindings+"\n  }\n}");
        } else {
            StringJoiner elements=new StringJoiner(",\n    ");
            for(var box:boxes) elements.add(box.json());
            if(id==2 && on) for(String leaf:new String[]{"stem","leaf","tip"})
                bindings+=",\n    \""+leaf+"\": \"spaceindustry:block/"+leaf+"\"";
            json("models/block/"+name,"""
                    {
                      "parent": "minecraft:block/block",
                      "textures": {
                        "particle": "#side",
                        "frame": "spaceindustry:block/frame",
                        %s
                      },
                      "elements": [
                        %s
                      ]
                    }""".formatted(bindings,elements));
        }
        if(!on) json("blockstates/"+key,"""
                {
                  "variants": {
                    "active=false": {"model": "spaceindustry:block/%1$s"},
                    "active=true": {"model": "spaceindustry:block/%1$s_active"}
                  }
                }""".formatted(key));
        return boxes;
    }

    // Orthographic preview. Trace one ray per screen pixel toward the front,
    // right and upper planes. A depth buffer handles overhangs and stems.
    static void render(BufferedImage img,int ox,int oy,int scale,String key,java.util.List<Box> boxes) {
        for(int px=-24*scale; px<24*scale; px++) for(int py=-42*scale;py<14*scale;py++) {
            double u=(px+.5)/scale,v=(py+.5)/scale;
            double nearest=-1000;
            int rgb=0;
            for(Box b:boxes) {
                for(int plane=0;plane<3;plane++) {
                    // u=.8(x-16)-.6(z-16), v=.3(x-16)+.4(z-16)-.866y
                    double depth=switch(plane) {
                        case 0 -> (b.Z-16+.6*u)/.8;
                        case 1 -> (b.X-16-.8*u)/.6;
                        default -> 2*(v+.866*b.Y);
                    };
                    if(depth<=nearest) continue;
                    double x=16+.8*u+.6*depth, z=16-.6*u+.8*depth, y=(.5*depth-v)/.866;
                    if(x<b.x-.0001||x>b.X+.0001||y<b.y-.0001||y>b.Y+.0001||z<b.z-.0001||z>b.Z+.0001) continue;
                    String mat=plane==2?b.top:b.side;
                    var t=tiles.get(switch(mat){case "side"->key;case "top"->key+"_top";default->mat;});
                    int i=Math.clamp((int)(plane==1?32-z:x),0,31);
                    int j=Math.clamp((int)(plane==2?z:32-y),0,31);
                    rgb=tone(t.getRGB(i,j),plane==2?1.06:plane==0?.91:.69);
                    nearest=depth;
                }
            }
            if(nearest>-1000) img.setRGB(ox+px,oy+py,rgb);
        }
    }
    static void label(Graphics2D g,String msg,int x,int y,int size,int color,boolean bold) {
        g.setFont(new Font("Microsoft YaHei",bold?Font.BOLD:Font.PLAIN,size));
        g.setColor(new Color(color));
        g.drawString(msg,x,y);
    }
    public static void main(String[] args) throws Exception {
        solid("frame",DARK);
        solid("stem",0x61912c);
        solid("leaf",0x81b936);
        solid("tip",0xc7ec5a);
        briquette();
        json("models/item/biomass_briquette","""
                {
                  "parent": "minecraft:item/generated",
                  "textures": {"layer0": "spaceindustry:item/biomass_briquette"}
                }""");
        var img=new BufferedImage(1600,1060,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0,0,new Color(0x1d2b39),0,1060,new Color(0x0c141f)));
        g.fillRect(0,0,1600,1060);
        g.setColor(new Color(0x314050));
        for(int i=40;i<1600;i+=20) for(int j=220;j<960;j+=20) g.fillRect(i,j,2,2);
        label(g,"SPACE INDUSTRY     /     FIRST FIRE                                            0.4",63,55,18,0x89a6b8,true);
        label(g,"空间工业 · 初燃",58,126,55,0xf5f0de,true);
        label(g,"设备状态图鉴",500,122,26,0x95b2c3,false);
        g.drawImage(tiles.get("biomass_briquette"),1240,32,108,108,null);
        label(g,"生物质压块",1365,91,28,0xffc36a,true);
        g.setColor(new Color(0x4a5961));
        g.drawLine(60,164,1540,164);
        for(int id=0;id<4;id++) {
            int x=236+376*id;
            label(g,"0"+(1+id),x-139,220,23,tone(PAINT[id],1.45),true);
            label(g,LABELS[id],x-89,222,30,0xf6f1e3,true);
            for(boolean on:new boolean[]{false,true}) {
                int y=on?536:910,s=on?7:5;
                var boxes=machine(id,on);
                g.setColor(new Color(0,0,0,80));
                g.fillOval(x-21*s,y-7*s,43*s,17*s);
                render(img,x,y,s,IDS[id]+(on?"_active":""),boxes);
                label(g,on?(id==2?"已播种":"运行中"):(id==2?"未播种":"已停机"),x-34,y+(on?116:98),
                        22,on?tone(PAINT[id],1.6):0x8da3b2,true);
            }
        }
        g.dispose();
        ImageIO.write(img,"png",Path.of("docs/machines-v04.png").toFile());
    }
}
