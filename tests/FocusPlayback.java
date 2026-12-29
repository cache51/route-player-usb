package dev.routelab.direct;

import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

/** Test the two independent pause reasons through a real loopback stream.
 * The renderer is deliberately never started. Reaching acquire ends the test stream. */
public final class FocusPlayback implements SlimClient.Host {
    private final CountDownLatch acquired = new CountDownLatch(1);
    public void status(String text) {}
    private Runnable duringStart;
    public void trace(String text) {
        if(text.equals("Stream request") && duringStart!=null){
            Runnable swap=duringStart;
            duringStart=null;
            swap.run();
        }
    }
    public void disconnected(String why) { throw new AssertionError(why); }
    public int acquire() { acquired.countDown(); return 0; }
    public void released() { throw new AssertionError(); }
    public void configure(ProcessBuilder b,int route) { throw new AssertionError(); }
    public void hold(int pid,boolean pause) { throw new AssertionError(); }
    public void event(String line) { throw new AssertionError(line); }

    private static Field field(String name) throws ReflectiveOperationException {
        Field f=SlimClient.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static void expect(DataInputStream in,String code) throws IOException {
        for(int i=0;i<8;i++){
            String opcode=new String(in.readNBytes(4),US_ASCII);
            int length=in.readInt();
            assert length>=0 && length<1024;
            byte[] data=in.readNBytes(length);
            if(opcode.equals("STAT") && new String(data,0,4,US_ASCII).equals(code))return;
        }
        throw new AssertionError("Missing "+code);
    }

    private void exercise(SlimClient.Server profile,int scenario) throws Exception {
        InetAddress local=InetAddress.getByName("127.0.0.1");
        try(ServerSocket socket=new ServerSocket(0,2,local);
            SlimClient client=new SlimClient(this,"",new byte[6],"unused","Route Player USB",profile)){
            socket.setSoTimeout(3000);
            Socket control=(Socket)field("control").get(client);
            control.connect(socket.getLocalSocketAddress());
            field("writer").set(client,new DataOutputStream(control.getOutputStream()));
            Method handle=SlimClient.class.getDeclaredMethod("handle",byte[].class);
            handle.setAccessible(true);
            try(Socket server=socket.accept()){
                server.setSoTimeout(3000);
                DataInputStream in=new DataInputStream(server.getInputStream());
                handle.invoke(client,ByteBuffer.allocate(22).put("audg".getBytes(US_ASCII)).array());
                byte[] get="GET /audio.flac HTTP/1.0\r\n\r\n".getBytes(US_ASCII);
                byte[] stream=ByteBuffer.allocate(28+get.length).put("strms0f".getBytes(US_ASCII))
                    .putShort(22,(short)socket.getLocalPort()).position(28).put(get).array();
                handle.invoke(client,stream);
                try(Socket audio=socket.accept()){
                    audio.getOutputStream().write("HTTP/1.0 200 OK\r\nContent-Length: 8\r\n\r\n".getBytes(US_ASCII));
                    expect(in,"STMl");
                    client.holdForFocus(true);
                    assert client.waitingForFocus();
                    handle.invoke(client,"strmu".getBytes(US_ASCII));
                    expect(in,"STMr");
                    assert !acquired.await(100,TimeUnit.MILLISECONDS) : "server overrode focus hold";
                    if(scenario==0){
                        handle.invoke(client,"strmp".getBytes(US_ASCII));
                        expect(in,"STMp");
                        client.holdForFocus(false);
                        assert !acquired.await(100,TimeUnit.MILLISECONDS) : "focus overrode manual pause";
                        handle.invoke(client,"strmu".getBytes(US_ASCII));
                        assert acquired.await(1,TimeUnit.SECONDS);
                        expect(in,"STMn");
                    }else{
                        if(scenario==1){
                            handle.invoke(client,"strmq".getBytes(US_ASCII));
                            expect(in,"STMf");
                        }else if(scenario==2){
                            client.interruptStream();
                            expect(in,"STMn");
                        }else{
                            // Remove the DAC during a focus hold. Reject requests
                            // during the gap and one spanning a complete swap.
                            client.suspendOutput();
                            expect(in,"STMn");
                            handle.invoke(client,stream);
                            expect(in,"STMn");
                            client.allowOutput();
                            duringStart=()->{client.suspendOutput();client.allowOutput();};
                            handle.invoke(client,stream);
                            expect(in,"STMn");
                            handle.invoke(client,"strmu".getBytes(US_ASCII));
                            expect(in,"STMr");
                        }
                        client.holdForFocus(false);
                        assert !acquired.await(100,TimeUnit.MILLISECONDS) : "stopped track restarted";
                    }
                    assert !client.waitingForFocus();
                    handle.invoke(client,"strmt".getBytes(US_ASCII));
                    expect(in,"STMt");
                    if(scenario==3){
                        // Same control connection. Only a new Play starts a request.
                        stream[5]='1';
                        handle.invoke(client,stream);
                        try(Socket next=socket.accept()){
                            next.getOutputStream().write("HTTP/1.0 200 OK\r\nContent-Length: 8\r\n\r\n".getBytes(US_ASCII));
                            assert acquired.await(1,TimeUnit.SECONDS):"fresh play blocked";
                            expect(in,"STMn");
                        }
                    }
                }
            }
        }
    }
    public static void main(String[] args) throws Exception {
        for(SlimClient.Server server:SlimClient.Server.values())
            for(int i=0;i<4;i++)new FocusPlayback().exercise(server,i);
    }
}
