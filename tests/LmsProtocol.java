package dev.routelab.direct;

import java.io.*;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Drive the release receiver's frame handler without a network or Android audio device. */
public final class LmsProtocol implements SlimClient.Host {
    private final List<String> notices=new ArrayList<>();
    private final ByteArrayOutputStream sent=new ByteArrayOutputStream();

    public void status(String text){notices.add(text);}
    public void disconnected(String why){throw new AssertionError(why);}
    public int acquire(){throw new AssertionError("Unexpected audio route");}
    public void released(){}
    public void configure(ProcessBuilder builder,int route){throw new AssertionError();}
    public void hold(int worker,boolean pause){throw new AssertionError();}
    public void event(String line){throw new AssertionError(line);}
    public void trace(String message){}

    private List<String> events() throws Exception {
        List<String> result=new ArrayList<>();
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(sent.toByteArray()));
        while(in.available()>0){
            assert new String(in.readNBytes(4),StandardCharsets.US_ASCII).equals("STAT");
            int size=in.readInt();
            assert size==53;
            result.add(new String(in.readNBytes(size),0,4,StandardCharsets.US_ASCII));
        }
        sent.reset();
        return result;
    }

    private void check(SlimClient.Server profile)throws Exception{
        try(SlimClient client=new SlimClient(this,"10.0.2.2",new byte[6],"unused","Route Player",profile)){
            Field out=SlimClient.class.getDeclaredField("writer");
            out.setAccessible(true);
            out.set(client,new DataOutputStream(sent));
            Method accept=SlimClient.class.getDeclaredMethod("handle",byte[].class);
            accept.setAccessible(true);
            byte[] start="strms".getBytes(StandardCharsets.US_ASCII);
            // An incomplete request exercises the error path without opening a stream.
            boolean lms=profile==SlimClient.Server.LMS;
            var rejected=List.of(lms?"STMc":"STMf","STMn");
            accept.invoke(client,start);
            assert events().equals(rejected);
            assert notices.get(notices.size()-1).contains(lms?"Fixed Volume":"Incomplete stream");
            byte[] gain=ByteBuffer.allocate(22).putInt(0x61756467).position(12).put((byte)1)
                    .put((byte)0).putInt(65536).putInt(65536).array();
            accept.invoke(client,gain);
            accept.invoke(client,start);
            assert events().equals(rejected);
            assert notices.get(notices.size()-1).contains(lms?"Fixed Volume":"Incomplete stream");
            gain[12]=0;
            accept.invoke(client,gain);
            accept.invoke(client,start);
            assert events().equals(rejected);
            assert notices.get(notices.size()-1).contains("Incomplete stream");
            accept.invoke(client,"strmq".getBytes(StandardCharsets.US_ASCII));
            assert events().equals(List.of("STMf"));
            assert notices.get(notices.size()-1).endsWith(profile.label);
        }
    }

    public static void main(String[] args)throws Exception{
        Set<String> keys=new HashSet<>();
        for(SlimClient.Server s:SlimClient.Server.values()){
            assert keys.add(s.addressKey);
            assert keys.add(s.identityKey(true));
            assert keys.add(s.identityKey(false));
            assert s.acceptsVolume(0,3840,3840);
            assert !s.acceptsVolume(1,65536,3840);
            new LmsProtocol().check(s);
        }
        assert SlimClient.Server.ROON.identityKey(false).equals("identity");
        assert SlimClient.Server.ROON.identityKey(true).equals("usb_id");
        assert SlimClient.Server.ROON.addressKey.equals("address");
    }
}
