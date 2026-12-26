package dev.routelab.direct;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;

/** Recommended AutoEq index. Only paths below this exact GitHub repository are eligible. */
final class AutoEq {
    static final String ROOT="/jaakkopasanen/AutoEq/master/results/";
    static final String HOST="raw.githubusercontent.com";
    static final String[] GROUPS={"All","Headphones","In-ear","Earbuds"};
    static final class Model {
        final String folder,name,provider,rig,search;
        final int group,offset,length;
        Model(String path,int start,int size){
            String[] parts=path.split("/",-1);
            if(parts.length!=3 || path.length()>400 || path.indexOf('\\')>=0)throw new IllegalArgumentException();
            for(String p:parts)if(p.isEmpty() || p.equals(".") || p.equals(".."))throw new IllegalArgumentException();
            for(int i=0;i<path.length();i++)if(Character.isISOControl(path.charAt(i)))throw new IllegalArgumentException();
            folder=path;provider=parts[0];rig=parts[1];name=parts[2];
            group=rig.endsWith("over-ear")?1:rig.endsWith("in-ear")?2:rig.endsWith("earbud")?3:0;
            search=key(name);
            offset=start;length=size;
        }
        String target(){return folder+"/"+name+" ParametricEQ.txt";}
        String cacheKey(){return UUID.nameUUIDFromBytes(folder.getBytes(StandardCharsets.UTF_8)).toString();}
        Peq prepare(String raw){
            Peq p=Peq.parse(raw);
            p.auto=true;p.name=Peq.clean(name);
            return p.asBaseline();
        }
        Peq offline(InputStream corpus)throws IOException{
            if(offset<0 || length<1 || length>Peq.IMPORT_BYTES)throw new IOException("Missing preset");
            DataInputStream in=new DataInputStream(corpus);
            if(in.skipBytes(offset)!=offset)throw new EOFException();
            byte[] bytes=new byte[length];in.readFully(bytes);
            return prepare(new String(bytes,StandardCharsets.UTF_8));
        }
    }
    static String key(String value){
        String normalized=Normalizer.normalize(value,Normalizer.Form.NFKD).toLowerCase(Locale.ROOT);
        StringBuilder result=new StringBuilder();
        for(int i=0;i<normalized.length();i++){
            char c=normalized.charAt(i);
            if(Character.isLetterOrDigit(c))result.append(c);
        }
        return result.toString();
    }
    static LinkedHashMap<String,Model> bundled(InputStream file)throws IOException{
        LinkedHashMap<String,Model> result=new LinkedHashMap<>();
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(file,StandardCharsets.UTF_8))){
            String row;
            while((row=reader.readLine())!=null){
                int first=row.indexOf('\t'),last=row.lastIndexOf('\t');
                Model m=new Model(row.substring(0,first),Integer.parseInt(row.substring(first+1,last)),
                        Integer.parseInt(row.substring(last+1)));
                result.put(m.folder,m);
            }
        }
        return result;
    }
    static List<Model> remote(String markdown,Map<String,Model> local)throws IOException{
        ArrayList<Model> result=new ArrayList<>();
        for(String row:markdown.split("\\r?\\n")){
            int start=row.lastIndexOf("](./");
            if(!row.startsWith("- [") || start<3 || !row.endsWith(")"))continue;
            try{
                String path=URLDecoder.decode(row.substring(start+4,row.length()-1).replace("+","%2B"),"UTF-8");
                Model model=local.get(path);
                if(model==null)model=new Model(path,-1,0);
                if(model.name.equals(row.substring(3,start)))result.add(model);
            }catch(IllegalArgumentException malformed){ /* invalid entries never replace a working preset */ }
        }
        if(result.size()<local.size()/2 || result.isEmpty())throw new IOException("Incomplete catalog");
        return result;
    }
    static List<Model> merge(Map<String,Model> local,List<Model> updates){
        LinkedHashMap<String,Model> all=new LinkedHashMap<>(local);
        for(Model m:updates)all.put(m.folder,m);
        ArrayList<Model> list=new ArrayList<>(all.values());
        list.sort((a,b)->a.name.compareToIgnoreCase(b.name));
        return list;
    }
    static String read(InputStream in,int limit)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buffer=new byte[8192];
        for(int n;(n=in.read(buffer))!=-1;){
            if(n+out.size()>limit)throw new IOException("File too large");
            out.write(buffer,0,n);
        }
        return out.toString("UTF-8");
    }
    static String download(String relative,int limit)throws IOException{
        URI uri;
        try{uri=new URI("https",HOST,ROOT+relative,null);}
        catch(URISyntaxException invalid){throw new IOException(invalid);}
        HttpURLConnection network=(HttpURLConnection)new URL(uri.toASCIIString()).openConnection();
        try{
            network.setInstanceFollowRedirects(false);
            network.setConnectTimeout(4000);network.setReadTimeout(6000);
            network.setRequestProperty("User-Agent","RoutePlayerUSB-AutoEq/1");
            if(network.getResponseCode()!=200)throw new IOException("AutoEq unavailable");
            try(InputStream input=network.getInputStream()){return read(input,limit);}
        }finally{network.disconnect();}
    }
}
