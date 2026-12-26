package dev.routelab.direct;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Filter definitions shared by both editors, the response graph and USB Direct. */
final class Peq {
    static final int PEAK=0, LOW=1, HIGH=2, BOTH=3, IMPORT_BYTES=1024*1024;
    static final int[] CENTERS={32,64,125,250,500,1000,2000,4000,8000,16000};
    static final String[] TYPES={"Peak","Low shelf","High shelf"}, CODES={"PK","LSC","HSC"};
    static final String[] QUICK={"bass","voice","top"}, SCOPE={"full","ends","mids"};
    static final String[] MODES={"Full range","Bass + treble","Mids only"};
    static final int[][] WEIGHTS={{1,1,1,1,1},{0,0,1,1,1},{1,1,-1,-1,0}};
    static final int[] QUICK_HZ={110,1500,6000}, QUICK_KIND={LOW,PEAK,HIGH};
    static final int MAGIC=0x32514552; // REQ2. A negative count is explicit integer bypass.
    static final class Band {
        double hz, gain, q;
        int kind, ears=BOTH, quick=-1;
        boolean on=true;
        Band(double hz,int kind,double gain,double q){
            this.hz=hz;this.kind=kind;this.gain=gain;this.q=q;
        }
        boolean same(Band b){
            return hz==b.hz && gain==b.gain && q==b.q && ears==b.ears && on==b.on && kind==b.kind;
        }
    }
    // Only our local store carries an original. Text imports cannot inject a reset target.
    private static final String ORIGINAL="# Route Player original ";
    String name="Flat",original;
    Peq asBaseline(){original=text();return this;}
    Peq resetBaseline(){return parse(original).asBaseline();}
    String stored(){
        if(original==null)return text();
        return ORIGINAL+Base64.getEncoder().encodeToString(original.getBytes(java.nio.charset.StandardCharsets.UTF_8))+
                "\n"+text();
    }
    static Peq restore(String data){
        if(!data.startsWith(ORIGINAL))return parse(data);
        int end=data.indexOf('\n');
        Peq p=parse(data.substring(end+1));
        p.original=new String(Base64.getDecoder().decode(data.substring(ORIGINAL.length(),end)),
                java.nio.charset.StandardCharsets.UTF_8);
        return p;
    }
    double trim,tilt;
    int scope;
    boolean auto=true;
    Band[] bands;
    Peq(){
        bands=new Band[CENTERS.length];
        for(int i=0;i<bands.length;i++){
            int k=i==0?LOW:i==bands.length-1?HIGH:PEAK;
            bands[i]=new Band(CENTERS[i],k,0,k==PEAK?1.2:.71);
        }
    }
    void add(Band b){
        bands=Arrays.copyOf(bands,bands.length+1);
        bands[bands.length-1]=b;
    }
    void remove(int i){
        if(bands.length<=1)return;
        System.arraycopy(bands,i+1,bands,i,bands.length-i-1);
        bands=Arrays.copyOf(bands,bands.length-1);
    }
    int addPeak(){
        double[] f=new double[bands.length+2];f[0]=20;f[1]=20000;
        for(int i=0;i<bands.length;i++)f[i+2]=bands[i].hz;
        Arrays.sort(f);
        double best=0,hz=1000;
        for(int i=1;i<f.length;i++)if(f[i]/f[i-1]>best){
            best=f[i]/f[i-1];hz=Math.round(Math.sqrt(f[i]*f[i-1]));
        }
        add(new Band(hz,PEAK,0,1.2));return bands.length-1;
    }
    static Band quickBand(int i,double gain){
        Band b=new Band(QUICK_HZ[i],QUICK_KIND[i],gain,i==1?.8:.71);
        b.quick=i;return b;
    }
    // Never commandeer a similar-looking filter from an imported preset.
    Band quick(int i){
        for(Band b:bands)if(b.quick==i && b.on && b.ears==BOTH && b.hz==QUICK_HZ[i] &&
                b.kind==QUICK_KIND[i] && b.q==(i==1?.8:.71) && Math.abs(b.gain)<=4)return b;
        return null;
    }
    double dial(int i){
        if(i==3)return tilt;
        Band b=quick(i);return b==null?0:b.gain;
    }
    void dial(int i,double v){
        if(i==3){tilt=check(v,-2,2);return;}
        check(v,-4,4);
        Band b=quick(i);
        if(b==null){
            for(Band old:bands)if(old.quick==i)old.quick=-1;
            add(quickBand(i,v));
        }else b.gain=v;
    }
    boolean hasBase(){
        int n=0;for(int i=0;i<3;i++)if(quick(i)!=null)n++;
        return n!=bands.length;
    }
    static final String[] FACTORY={"Flat","Warm contour","Vocal focus","Soft treble",
            "Neutral","Gentle warmth","Clear voices","Smooth highs"};
    static Peq factory(int index){
        Peq p=new Peq();p.name=FACTORY[index];
        double[][] shapes={{},{4,1.8,1,-1,-2.4,-.8,1.3,2.8,-1.6,.8},
                {-1.5,-1,-.7,-1.6,0,1.7,2.4,.8,-.7,0},{1,0,0,0,0,0,-.8,-2,-3,-2.5},
                {0,0,0},{1.5,.5,-1},{-.5,1.5,0},{0,0,-1.5}};
        if(index>=4)p.bands=new Band[3];
        for(int i=0;i<shapes[index].length;i++){
            if(index>=4)p.bands[i]=quickBand(i,shapes[index][i]);
            else p.bands[i].gain=shapes[index][i];
        }
        return p;
    }
    // Same complementary shelf pairs as the HTML preview. A tilt unit is dB/octave.
    List<Band> shelves(){
        ArrayList<Band> result=new ArrayList<>();
        if(tilt==0)return result;
        int[] weights=WEIGHTS[scope];
        for(int i=0;i<weights.length;i++)if(weights[i]!=0){
            for(int side=-1;side<=1;side+=2){
                double f=Math.round(633*Math.pow(2,side*(i+.5))*1e8)/1e8;
                result.add(new Band(f,side<0?LOW:HIGH,side*weights[i]*tilt,.6));
            }
        }
        return result;
    }


    // RBJ biquads. The shelf input is Q, not a dB/octave slope.
    static final class Filter {
        final double b0,b1,b2,a1,a2;
        final int mask;
        Filter(Band b,int rate){
            mask=b.on && b.gain!=0 ? b.ears:0;
            double w=2*Math.PI*b.hz/rate, c=Math.cos(w), a=Math.pow(10,b.gain/40);
            double alpha=Math.sin(w)/(2*b.q), t=2*Math.sqrt(a)*alpha;
            double u=a+1,v=a-1,d;
            if(b.kind==LOW){
                d=u+v*c+t;
                b0=a*(u-v*c+t)/d;b1=2*a*(v-u*c)/d;b2=a*(u-v*c-t)/d;
                a1=-2*(v+u*c)/d;a2=(u+v*c-t)/d;
            }else if(b.kind==HIGH){
                d=u-v*c+t;
                b0=a*(u+v*c+t)/d;b1=-2*a*(v+u*c)/d;b2=a*(u+v*c-t)/d;
                a1=2*(v-u*c)/d;a2=(u-v*c-t)/d;
            }else{
                d=1+alpha/a;
                b0=(1+alpha*a)/d;b1=-2*c/d;b2=(1-alpha*a)/d;
                a1=b1;a2=(1-alpha/a)/d;
            }
        }
        // Squared magnitude after multiplying numerator and denominator by exp(jw).
        double power(double c,double s){
            double r=(b0+b2)*c+b1, i=(b0-b2)*s;
            double x=(1+a2)*c+a1, y=(1-a2)*s;
            return (r*r+i*i)/(x*x+y*y);
        }
    }


    static byte[] bypass(){
        return ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).putInt(MAGIC).putInt(-1).putDouble(1).array();
    }
    static final class Response {
        final Filter[] filters;
        final int rate;
        final boolean split;
        final double peak,level,preamp,span;
        double trim;
        Response(Peq p,int sampleRate){
            if(sampleRate<44100 || sampleRate>384000)throw new IllegalArgumentException("Unsupported sample rate");
            rate=sampleRate;
            ArrayList<Filter> list=new ArrayList<>();
            boolean stereo=false;
            for(Band b:p.bands)if(b.on && b.gain!=0){
                list.add(new Filter(b,rate));stereo|=b.ears!=BOTH;
            }
            for(Band b:p.shelves())list.add(new Filter(b,rate));
            filters=list.toArray(new Filter[0]);split=stereo;
            double max=0,min=0,sum=0,weight=0,base=Double.NEGATIVE_INFINITY;
            for(int i=0;i<=1024;i++){
                double hz=20*Math.exp(i*Math.log(1000)/1024);
                double l=db(hz,1),r=split?db(hz,2):l;
                max=Math.max(max,Math.max(l,r));min=Math.min(min,Math.min(l,r));
                double k=hz*hz;
                double w=k/(k+20.6*20.6)*12194*12194/(k+12194*12194)
                        *k/Math.sqrt((k+107.7*107.7)*(k+737.9*737.9));
                double next=Math.max(base,Math.max(l,r));
                sum=sum*Math.pow(10,(base-next)/10)+.5*(Math.pow(10,(l-next)/10)+Math.pow(10,(r-next)/10))*w*w;
                base=next;weight+=w*w;
            }
            for(int ear=1;ear<=(split?2:1);ear++){
                max=Math.max(max,Math.max(db(0,ear),db(rate*.5,ear)));
                // Avoid quadratic work on very large imports.
                if(filters.length<=512)for(Band b:p.bands)if(b.on&&b.gain!=0)max=Math.max(max,db(b.hz,ear));
            }
            peak=max;span=Math.max(max,-min);level=base+10*Math.log10(sum/weight);
            preamp=trim=p.auto?Math.min(p.trim,peak>.0001?-Math.ceil((peak+.5)*10)/10:0):p.trim;
        }
        double db(double hz,int ear){
            double w=2*Math.PI*hz/rate,c=Math.cos(w),s=Math.sin(w),value=1,total=0;
            for(Filter f:filters)if((f.mask&ear)!=0){
                value*=f.power(c,s);
                if(value<1e-60 || value>1e60){total+=10*Math.log10(value);value=1;}
            }
            return total+10*Math.log10(value);
        }
        void match(Response other){
            trim=preamp+Math.min(0,other.level+other.preamp-level-preamp);
        }
        byte[] packet(boolean enabled){
            if(!enabled)return bypass();
            ByteBuffer out=ByteBuffer.allocate(16+48*filters.length).order(ByteOrder.LITTLE_ENDIAN);
            out.putInt(MAGIC).putInt(filters.length).putDouble(Math.pow(10,trim/20));
            for(Filter f:filters)out.putLong(f.mask).putDouble(f.b0).putDouble(f.b1).putDouble(f.b2)
                    .putDouble(f.a1).putDouble(f.a2);
            return out.array();
        }
    }

    // Equalizer APO text only. Never execute commands, references or includes.
    private static final String NUMBER="([+-]?(?:[0-9]{1,7}(?:\\.[0-9]{0,12})?|\\.[0-9]{1,12})(?:[eE][+-]?[0-9]{1,3})?)";
    private static final Pattern PRE=Pattern.compile("(?i)Preamp:\\s*"+NUMBER+"\\s*dB");
    private static final Pattern CH=Pattern.compile("(?i)Channel:\\s*(L|R|Left|Right|1|2|ALL|L\\s+R|1\\s+2|Stereo)");
    private static final Pattern FILTER=Pattern.compile("(?i)Filter(?:\\s+\\d+)?:\\s*(ON|OFF)\\s+(PK|PEQ|LSC?|HSC?)\\s+Fc\\s+"+
            NUMBER+"\\s*Hz\\s+Gain\\s+"+NUMBER+"\\s*dB(?:\\s+Q\\s+"+NUMBER+")?");
    private static final Pattern META=Pattern.compile("# Route Player tilt v1 (-?\\d\\.\\d{2}) (full|ends|mids) (\\d{1,2})");
    static double check(double n,double min,double max){
        if(!(n>=min && n<=max))throw new IllegalArgumentException("Expected "+min+" to "+max);
        return Math.rint(n*1e8)/1e8;
    }
    static Peq parse(String txt){
        Peq p=new Peq();p.auto=false;p.name="Imported";
        ArrayList<Band> list=new ArrayList<>();
        int ear=BOTH,line=0,quick=-1;
        boolean pre=false;
        Matcher tag=null;
        for(String row:txt.replace("\ufeff","").split("\\r\\n?|\\n")){
            ++line;
            String v=row.trim();
            if(v.startsWith("# Name: "))p.name=clean(v.substring(8));
            if(v.equals("# Auto headroom"))p.auto=true;
            if(v.startsWith("# Route Player tone "))quick=Arrays.asList(QUICK).indexOf(v.substring("# Route Player tone ".length()));
            Matcher meta=META.matcher(v);if(meta.matches())tag=meta;
            int end=v.indexOf('#');if(end>=0)v=v.substring(0,end).trim();
            if(v.isEmpty())continue;
            v=v.replace('−','-');
            Matcher m;
            try{
                if((m=PRE.matcher(v)).matches()&&!pre&&ear==BOTH){
                    p.trim=check(Double.parseDouble(m.group(1)),-60,0);pre=true;
                }else if((m=CH.matcher(v)).matches()){
                    String channel=m.group(1).toUpperCase(Locale.ROOT);
                    ear=switch(channel){case "L","1","LEFT"->1;case "R","2","RIGHT"->2;default->BOTH;};
                }else if((m=FILTER.matcher(v)).matches()){
                    String code=m.group(2).toUpperCase(Locale.ROOT);
                    int kind=code.startsWith("P")?PEAK:code.startsWith("L")?LOW:HIGH;
                    if(m.group(5)==null && (kind==PEAK || code.endsWith("C")))
                        throw new IllegalArgumentException("Missing Q");
                    Band b=new Band(check(Double.parseDouble(m.group(3)),20,20000),kind,
                            check(Double.parseDouble(m.group(4)),-24,24),
                            m.group(5)==null?.70710678:check(Double.parseDouble(m.group(5)),.1,100));
                    b.on=m.group(1).equalsIgnoreCase("ON");b.ears=ear;b.quick=quick;quick=-1;
                    list.add(b);
                }else throw new IllegalArgumentException("Unsupported setting. Use a peak or shelf text preset.");
            }catch(IllegalArgumentException bad){
                throw new IllegalArgumentException("Line "+line+". "+bad.getMessage());
            }
        }
        if(list.isEmpty())throw new IllegalArgumentException("No PEQ filters found");
        // Only recover our tilt dial when our tag and every generated shelf still agree.
        // GraphWorks shelves and externally edited shelves stay ordinary bands.
        if(tag!=null&&Math.abs(Double.parseDouble(tag.group(1)))<=2){
            p.tilt=Double.parseDouble(tag.group(1));p.scope=Arrays.asList(SCOPE).indexOf(tag.group(2));
            List<Band> extra=p.shelves();int start=list.size()-extra.size();
            boolean match=start>0&&extra.size()==Integer.parseInt(tag.group(3));
            for(int i=0;match&&i<extra.size();i++)match=extra.get(i).same(list.get(start+i));
            if(match)list.subList(start,list.size()).clear();
            else{p.tilt=0;p.scope=0;}
        }
        p.bands=list.toArray(new Band[0]);
        return p;
    }
    static String clean(String name){
        String n=name.replaceAll("[\\p{Cntrl}]"," ").trim();
        return n.isEmpty()?"Custom":n.substring(0,Math.min(n.length(),96));
    }
    private static String num(double v){
        String s=Double.toString(v);
        return s.contains("E")?java.math.BigDecimal.valueOf(v).toPlainString():s;
    }
    String text(){
        StringBuilder s=new StringBuilder("# Name: ").append(clean(name)).append('\n');
        if(auto)s.append("# Auto headroom\n");
        s.append("Preamp: ").append(num(trim)).append(" dB\n");
        List<Band> extra=shelves();
        if(tilt!=0||scope!=0)s.append(String.format(Locale.US,"# Route Player tilt v1 %.2f %s %d\n",tilt,SCOPE[scope],extra.size()));
        int ear=BOTH;
        for(int i=0;i<bands.length+extra.size();i++){
            Band b=i<bands.length?bands[i]:extra.get(i-bands.length);
            if(b.quick>=0)s.append("# Route Player tone ").append(QUICK[b.quick]).append('\n');
            if(ear!=b.ears){
                ear=b.ears;
                s.append("Channel: ").append(ear==1?"L":ear==2?"R":"ALL").append('\n');
            }
            s.append("Filter ").append(i+1).append(": ").append(b.on?"ON ":"OFF ")
                    .append(CODES[b.kind]).append(" Fc ").append(num(b.hz)).append(" Hz Gain ")
                    .append(num(b.gain)).append(" dB Q ").append(num(b.q)).append('\n');
        }
        return s.toString();
    }
}
