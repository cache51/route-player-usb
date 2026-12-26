package dev.routelab.direct;

import java.io.*;
import java.nio.file.*;

/** Also produces the exact coefficient blocks consumed by the native engine test. */
public class PeqChecks {
    public static void main(String[] args)throws IOException{
        Peq p=Peq.parse("Preamp: -1.5 dB\nChannel: L\nFilter 1: ON PK Fc 1000 Hz Gain -6 dB Q 1.41\n"+
                "Channel: R\nFilter 2: OFF HSC Fc 4000 Hz Gain 2 dB Q 0.7");
        assert p.text().equals(Peq.parse(p.text()).text());
        assert p.bands[0].ears==1 && !p.bands[1].on && p.bands[1].ears==2;
        for(String invalid:new String[]{"", "Preamp: 3 dB\n"+p.text(), p.text()+"\nInclude: more.txt",
                p.text().replace("Q 1.41","Q NaN"),p.text().replace("Q 1.41","Q 0"),
                p.text().replace("1000.0 Hz","10 Hz"),p.text()+p.text(),p.text().replace("-6.0 dB","25 dB")}){
            try{Peq.parse(invalid);throw new AssertionError(invalid);}
            catch(IllegalArgumentException expected){}
        }
        Peq e3=Peq.parse(Files.readString(Paths.get("app/src/main/assets/presets/E3.txt")));
        assert e3.bands.length==10 && e3.trim==-1 && e3.bands[8].q==6 && e3.auto;
        int variant=0;
        for(String switches:new String[]{"00","01","10","11"}){
            Peq inEar=Peq.parse(Files.readString(Paths.get("app/src/main/assets/presets/PP8-"+switches+".txt")));
            assert inEar.bands.length==10 && inEar.auto && inEar.name.contains("ProPhile 8");
            assert inEar.trim==(switches.endsWith("1")?-3.5:-6.2);
            assert inEar.bands[0].gain==new double[]{7.5,2.2,6.6,2.5}[variant++];
            assert inEar.text().equals(Peq.parse(inEar.text()).text());
            for(int hz:new int[]{44100,48000,88200,96000,176400,192000,352800,384000}){
                Peq.Response resp=new Peq.Response(inEar,hz);
                assert resp.peak+resp.trim<=-.49;
                assert resp.packet(true).length==496 && Double.isFinite(resp.level);
                assert java.util.Arrays.equals(resp.packet(false),Peq.bypass());
            }
        }
        e3.dial(0,2);
        assert e3.hasBase() && e3.bands.length==11 && e3.bands[0].gain==-.2;
        assert Peq.parse(e3.text()).dial(0)==2;
        e3.remove(10);
        StringBuilder example=new StringBuilder("\ufeff# GraphWorks / APO format\r\nPreamp: −3 dB\r\nChannel: Left\r\n");
        for(int i=1;i<=1000;i++)example.append("Filter "+i+": ON PK Fc 1000 Hz Gain -0.1875 dB Q 1.41\r\n");
        Peq many=Peq.parse(example.toString());
        assert many.bands.length==1000 && Peq.parse(many.text()).bands.length==1000;
        assert Math.abs(new Peq.Response(many,44100).db(1000,1)+187.5)<1e-5;
        assert many.addPeak()==1000;
        many.bands=java.util.Arrays.copyOf(many.bands,32);
        many.dial(3,.35);
        for(int i=0;i<3;i++){
            Peq s=Peq.factory(5);s.scope=i;s.dial(3,-.55);
            Peq copy=Peq.parse(s.text());
            assert copy.scope==i && copy.dial(3)==-.55 && copy.bands.length==3 && !copy.hasBase();
            String plain=s.text().replaceAll("(?m)^#.*$","");
            Peq external=Peq.parse(plain);
            assert external.tilt==0 && external.bands.length==3+s.shelves().size();
            Peq.Response a=new Peq.Response(copy,48000),b=new Peq.Response(external,48000);
            for(int f:new int[]{20,110,633,1500,12000,20000})assert Math.abs(a.db(f,1)-b.db(f,1))<1e-7;
            assert java.util.Arrays.equals(a.packet(false),Peq.bypass());
        }
        p.trim=0;
        for(int rate:new int[]{44100,48000,88200,96000,176400,192000,352800,384000}){
            Peq.Response r=new Peq.Response(p,rate);
            Peq.Response headphones=new Peq.Response(e3,rate);
            assert headphones.peak+headphones.trim<=-.49;
            assert Math.abs(r.db(1000,1)+6)<1e-6 && r.db(1000,2)==0;
            Peq.Response a=new Peq.Response(Peq.factory(1),rate),b=new Peq.Response(Peq.factory(0),rate);
            assert a.peak+a.trim<=-.49;
            assert Math.abs(a.db(0,1)-4)<1e-5 && Math.abs(a.db(rate*.5,2)-.8)<1e-5;
            a.match(b);b.match(a);
            assert a.trim<=a.preamp && b.trim<=b.preamp && Math.abs(a.trim+a.level-b.trim-b.level)<1e-8;
            try(OutputStream out=Files.newOutputStream(Paths.get(args[0],rate+".bin"))){
                out.write(a.packet(false));out.write(r.packet(true));out.write(a.packet(true));
                out.write(new Peq.Response(many,rate).packet(true));out.write(new Peq.Response(e3,rate).packet(true));
            }
        }
    }
}
