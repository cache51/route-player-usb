package dev.routelab.direct;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public class AutoEqChecks {
    public static void main(String[] args)throws Exception{
        Path root=Paths.get("app/src/main/assets/autoeq");
        Map<String,AutoEq.Model> all=AutoEq.bundled(Files.newInputStream(root.resolve("models.tsv")));
        byte[] presets=Files.readAllBytes(root.resolve("presets.txt"));
        assert all.size()>6000;
        int[] totals=new int[4];
        for(AutoEq.Model m:all.values()){
            totals[m.group]++;
            Peq p=m.offline(new ByteArrayInputStream(presets));
            assert p.bands.length>0 && p.auto && p.name.equals(m.name):m.name;
            String baseline=p.text();
            p.dial(0,1);p.dial(3,-.25);
            Peq mine=Peq.restore(p.stored());
            assert mine.bands.length==p.bands.length && mine.dial(0)==1 && mine.dial(3)==-.25;
            assert mine.resetBaseline().text().equals(baseline);
            assert !mine.text().contains("# Route Player original");
        }
        assert totals[0]==0;
        assert AutoEq.key(" ProPhile-8 ").equals("prophile8");
        assert AutoEq.key("HD 6XX").equals("hd6xx");
        System.out.println("Validated "+all.size()+" baselines, save and reset. Groups "+Arrays.toString(totals));
        String extra="- [Alpha + 5](./example/in-ear/Alpha%20+%205)\n- [x](./../in-ear/x)\n- [x](./src/%2E%2E/x)\n";
        List<AutoEq.Model> mock=AutoEq.remote(extra,Collections.emptyMap());
        assert mock.size()==1 && mock.get(0).name.equals("Alpha + 5") && mock.get(0).offset==-1;
        assert AutoEq.merge(all,mock).size()==all.size()+1;
        if(args.length>0){
            String index=AutoEq.download("README.md",3<<20);
            List<AutoEq.Model> online=AutoEq.remote(index,all);
            assert online.size()>=all.size();
            System.out.println("Live index "+online.size());
            for(String name:new String[]{"Dan Clark Audio E3","InEar ProPhile-8 (bass, treble)","Sennheiser HD 600"}){
                AutoEq.Model m=online.stream().filter(x->x.name.equals(name)).findFirst().orElseThrow();
                Peq current=m.prepare(AutoEq.download(m.target(),Peq.IMPORT_BYTES));
                assert current.text().equals(m.offline(new ByteArrayInputStream(presets)).text());
                System.out.println("Live and bundled match "+name);
            }
        }
    }
}
