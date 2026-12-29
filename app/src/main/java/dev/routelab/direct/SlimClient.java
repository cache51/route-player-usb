package dev.routelab.direct;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

/** Outbound, single-zone SlimProto client for a user-selected LAN server. */
final class SlimClient implements Runnable, Closeable {
    enum Server {
        ROON("Roon","Roon Server","address"), LMS("LMS","Lyrion Music Server","lms_address");
        final String label, title, addressKey;
        Server(String label,String title,String addressKey) {
            this.label=label; this.title=title; this.addressKey=addressKey;
        }
        String identityKey(boolean usb){
            return (this==LMS?"lms_":"")+(usb?"usb_id":"identity");
        }
        boolean acceptsVolume(int adjust,int left,int right){
            // LMS can send the old slider gain even when digital volume is disabled.
            // A variable slider at 100% is not equivalent to disabling it.
            return adjust==0 || (this==ROON && left==65536 && right==65536);
        }
    }
    final Server server;
    private final String zoneName;
    interface Host {
        void status(String text);
        void disconnected(String why);
        int acquire();
        void released();
        void configure(ProcessBuilder renderer,int route) throws IOException;
        void hold(int worker,boolean pause);
        void event(String line);
        void trace(String message);
    }
    private final Host host;
    private final String address, renderer;
    private final byte[] id;
    private final Socket control=new Socket();
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    private final ExecutorService jobs=Executors.newSingleThreadExecutor();
    private final long boot=System.nanoTime();
    private DataOutputStream writer;
    private volatile boolean closed;
    private volatile Song current;
    // A stream command that straddles a DAC swap belongs to the old output.
    private volatile Object outputTicket=new Object();
    void suspendOutput(){
        outputTicket=null;
        interruptStream();
    }
    void allowOutput(){outputTicket=new Object();}
    private volatile boolean fixed;
    private boolean receivedGain;

    SlimClient(Host host,String address,byte[] id,String renderer,String zoneName,Server server) {
        this.server=server;
        fixed=server==Server.ROON;
        this.zoneName=zoneName;
        this.host=host;
        this.address=address;
        this.id=id.clone();
        this.renderer=renderer;
    }

    String address(){return address;}
    private static void shut(Closeable c) {try {c.close();} catch(IOException ignored){}}
    @Override public void close() {
        closed=true;
        shut(control);
        Song s=current;
        if(s!=null) s.stop();
        jobs.shutdownNow();
        timer.shutdownNow();
    }
    private synchronized void send(String opcode,byte[] payload) throws IOException {
        writer.writeBytes(opcode);
        writer.writeInt(payload.length);
        writer.write(payload);
        writer.flush();
    }
    private void name() throws IOException {send("SETD",("\0"+zoneName+"\0").getBytes(US_ASCII));}
    private void status(String event,int timestamp) throws IOException {
        Song s=current;
        long now=(System.nanoTime()-boot)/1000000;
        int ms=s==null?0:s.elapsed;
        int queued=s==null?0:s.queued;
        long received=s==null?0:s.bytes;
        byte[] frame=ByteBuffer.allocate(53).put(event.getBytes(US_ASCII)).put(new byte[3])
                .putInt(1024*1024).putInt(queued).putLong(received).putShort((short)-1)
                .putInt((int)now).putInt(2097152).putInt(s!=null && s.open?65536:0)
                .putInt(ms/1000).putShort((short)0).putInt(ms).putInt(timestamp).putShort((short)0).array();
        send("STAT",frame);
    }
    static InetAddress localServer(String address) throws IOException {
        if(!address.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) throw new IOException("Enter the server IPv4 address.");
        InetAddress ip=InetAddress.getByName(address);
        if(ip.isLoopbackAddress() || ip.isMulticastAddress() || ip.isAnyLocalAddress()) throw new IOException("Choose a LAN server.");
        int target=ByteBuffer.wrap(ip.getAddress()).getInt();
        for(NetworkInterface nic:java.util.Collections.list(NetworkInterface.getNetworkInterfaces())) {
            for(InterfaceAddress iface:nic.getInterfaceAddresses()) {
                if(!(iface.getAddress() instanceof Inet4Address)) continue;
                int prefix=iface.getNetworkPrefixLength();
                if(prefix<=0 || prefix>32) continue;
                int mask=-1<<(32-prefix);
                int here=ByteBuffer.wrap(iface.getAddress().getAddress()).getInt();
                if((target&mask)==(here&mask) && target!=here && !ip.equals(iface.getBroadcast())) return ip;
            }
        }
        throw new IOException("Connect to the same LAN as the music server.");
    }
    private String volumeHint() {
        return server==Server.LMS?"LMS · Set this player to Fixed Volume":"Select Fixed Volume in Roon";
    }
    private String ready() {
        return fixed?"Ready · Select "+zoneName+" in "+server.label:volumeHint();
    }
    @Override public void run() {
        String why=null;
        try {
            InetAddress ip=localServer(address);
            why=server==Server.LMS?"Check LMS address and TCP port 3483.":"Check server IP and enable Squeezebox in Roon.";
            control.connect(new InetSocketAddress(ip,3483),5000);
            control.setTcpNoDelay(true);
            control.setKeepAlive(true);
            control.setSoTimeout(120000);
            writer=new DataOutputStream(new BufferedOutputStream(control.getOutputStream()));
            DataInputStream reader=new DataInputStream(new BufferedInputStream(control.getInputStream()));
            String cap="Model=squeezelite,ModelName="+(zoneName.equals("Route Player USB")?zoneName:"Route Player")+",MaxSampleRate=192000,HasDigitalOut=1,Firmware=0.7,pcm,flc";
            send("HELO",ByteBuffer.allocate(36+cap.length()).put((byte)12).put((byte)0).put(id)
                    .put(new byte[28]).put(cap.getBytes(US_ASCII)).array());
            name();
            why=server.label+" disconnected. Tap Roon / LMS to reconnect.";
            host.status(server==Server.LMS?"Waiting for LMS player settings…":"Connected · Enable "+zoneName+" in Roon");
            timer.scheduleAtFixedRate(()->{
                try {Song s=current; if(s!=null && s.open && !s.paused) status("STMt",0);}
                catch(IOException e){shut(control);}
            },1,1,TimeUnit.SECONDS);
            while(!closed) {
                int n=reader.readUnsignedShort();
                if(n<4) throw new IOException("Invalid command");
                byte[] packet=new byte[n];
                reader.readFully(packet);
                handle(packet);
            }
        } catch(Exception e) {
            if(!closed) {
                if(why==null)why=e instanceof IOException?e.getMessage():"Check the server address.";
                host.trace("Connection "+e.getClass().getSimpleName());
                host.disconnected(why);
            }
        } finally {close();}
    }
    private void clear() {
        Song s=current;
        current=null;
        if(s!=null) s.stop();
    }
    // Audio focus belongs to this stream, not the lifetime of the player.
    // Never translate a local interruption into a remote Play command.
    boolean waitingForFocus() {
        Song s=current;
        return s!=null && !s.stopped && s.focusHold;
    }
    void holdForFocus(boolean hold) {
        Song s=current;
        if(s!=null)s.focus(hold);
    }
    void interruptStream() {
        Song s=current;
        if(s==null || s.stopped || closed)return;
        s.stop();
        // Notify the server of an interrupted track off the Android main thread.
        // Keep the control connection and USB authorization for the next Play.
        try {
            timer.execute(()->{
                if(closed || current!=s)return;
                try{status("STMn",0);}catch(IOException e){shut(control);}
            });
        } catch(RejectedExecutionException ignored) { /* receiver already closed */ }
    }
    private void handle(byte[] b) throws IOException {
        Object ticket=outputTicket;
        String cmd=new String(b,0,4,US_ASCII);
        ByteBuffer packet=ByteBuffer.wrap(b);
        Song s=current;
        if(cmd.equals("setd") && b.length==5 && b[4]==0) {name();return;}
        if(cmd.equals("aude") && b.length>=6 && b[4]==0 && b[5]==0) {
            clear();
            host.status("Receiver idle");
            return;
        }
        if(cmd.equals("audg") && b.length>=22) {
            int l=packet.getInt(14),r=packet.getInt(18);
            boolean allowed=server.acceptsVolume(b[12],l,r);
            boolean changed=!receivedGain || allowed!=fixed;
            if(server==Server.LMS && !receivedGain)host.status("Connected · "+zoneName+" in LMS");
            receivedGain=true;
            fixed=allowed;
            host.trace("Volume adjust="+b[12]+" L="+l+" R="+r);
            if(!fixed && s!=null && !s.stopped) {clear();host.status(volumeHint());status("STMn",0);}
            else if(server==Server.LMS && changed)host.status(ready());
            return;
        }
        if(cmd.equals("cont")) {if(s!=null) s.resume();return;}
        if(!cmd.equals("strm") || b.length<5) return;
        char op=(char)b[4];
        if(op=='t') {status("STMt",b.length>=22?packet.getInt(18):0);return;}
        host.trace("Transport "+op);
        switch(op) {
            case 'f','q' -> {clear();status("STMf",0);host.status(ready());}
            case 'p' -> {if(s!=null)s.pause();status("STMp",0);}
            case 'u' -> {if(s!=null)s.resume();status("STMr",0);}
            case 's' -> {
                clear();
                // LMS ignores errors until it sees STMc for this stream. Keep
                // Roon's established flush/start ordering on its own profile.
                status(server==Server.LMS?"STMc":"STMf",0);
                if(!fixed) {status("STMn",0);host.status(volumeHint());return;}
                if(ticket==null || ticket!=outputTicket){status("STMn",0);return;}
                try {
                    Song next=new Song(b);
                    current=next;
                    if(ticket!=outputTicket){next.stop();status("STMn",0);return;}
                    if(server==Server.ROON)status("STMc",0);
                    jobs.execute(next);
                } catch(IOException e){status("STMn",0);host.status(e.getMessage());}
            }
            default -> { }
        }
    }

    static final class Format {
        final String type;
        final int hz,bits;
        Format(byte[] b) throws IOException {
            if(b.length<28) throw new IOException("Incomplete stream command.");
            if(b[6]=='f'){type="flac"; hz=bits=0;return;}
            if(b[6]!='p' || b[9]!='2' || (b[10]!='1' && b[10]!='0')) throw new IOException("Use stereo FLAC or PCM.");
            type=b[10]=='0'?"be":"le";
            bits=(b[7]-'0'+1)*8;
            hz=switch(b[8]-'0') {
                case 3->44100; case 4->48000; case 9->96000; case 10->88200;
                case 11->176400; case 12->192000; case 13->352800; case 14->384000;
                default->0;
            };
            if(hz==0 || (bits!=16 && bits!=24 && bits!=32)) throw new IOException("Unsupported PCM format.");
        }
    }
    static String line(InputStream input) throws IOException {
        StringBuilder text=new StringBuilder();
        while(text.length()<8192) {
            int c=input.read();
            if(c<0) throw new EOFException();
            if(c=='\n') return text.toString();
            if(c!='\r') text.append((char)c);
        }
        throw new IOException("Oversize HTTP header");
    }
    // HTTP/1.x framing only, with no redirects, cookies or system proxy.
    static class Body extends InputStream {
        final InputStream raw;
        final String header;
        final boolean chunked;
        long left;
        boolean first=true,eof;
        Body(InputStream input) throws IOException {
            raw=input;
            String status=line(raw);
            if(!status.matches("HTTP/1\\.[01] 20[06]( .*|$)")) throw new IOException("Server rejected stream");
            StringBuilder text=new StringBuilder(status+"\r\n");
            boolean chunks=false;
            long len=-1;
            while(text.length()<32768) {
                String s=line(raw);
                text.append(s).append("\r\n");
                if(s.isEmpty())break;
                String lower=s.toLowerCase(Locale.ROOT);
                if(lower.startsWith("content-length:")) len=Long.parseLong(lower.substring(15).trim());
                if(lower.startsWith("transfer-encoding:")) {
                    if(!lower.substring(18).trim().equals("chunked")) throw new IOException("Unsupported transfer");
                    chunks=true;
                }
            }
            if(text.length()>=32768 || len< -1) throw new IOException("Invalid HTTP framing");
            header=text.toString();
            chunked=chunks;
            left=chunks?0:len;
        }
        @Override public int read() throws IOException {byte[] one=new byte[1];return read(one,0,1)<0?-1:one[0]&255;}
        @Override public int read(byte[] b,int off,int n) throws IOException {
            if(n==0)return 0;
            if(eof)return -1;
            if(chunked && left==0) {
                if(!first && !line(raw).isEmpty()) throw new IOException("Chunk length mismatch");
                first=false;
                left=Long.parseLong(line(raw).split(";",2)[0].trim(),16);
                if(left<0)throw new IOException("Bad chunk");
            }
            if(left==0){eof=true;return -1;}
            int got=raw.read(b,off,left<0?n:(int)Math.min(n,left));
            if(got<0 && left>0) throw new EOFException();
            if(left>0)left-=got;
            return got;
        }
    }
    private final class Song implements Runnable {
        final Socket stream=new Socket();
        final byte[] request;
        final Format fmt;
        final int port;
        volatile Process proc;
        volatile boolean stopped,paused,focusHold,open;
        volatile int elapsed,queued,worker;
        volatile long bytes;
        Song(byte[] b) throws IOException {
            host.trace("Stream request");
            fmt=new Format(b);
            ByteBuffer packet=ByteBuffer.wrap(b);
            port=packet.getShort(22)&65535;
            int target=packet.getInt(24);
            int peer=ByteBuffer.wrap(control.getInetAddress().getAddress()).getInt();
            if(port<1024 || (target!=0 && target!=peer) || (b[15]&32)!=0) throw new IOException("Use a local "+server.label+" stream.");
            request=Arrays.copyOfRange(b,28,b.length);
            String req=new String(request,US_ASCII);
            if(request.length>16384 || !req.startsWith("GET /") || req.indexOf('\0')>=0 || (req.contains("\r\n\r\n") && req.indexOf("\r\n\r\n")!=req.length()-4)) throw new IOException("Unsupported stream request.");
            paused=b[5]=='0' || b[5]=='2';
        }
        synchronized void change(boolean value) {
            paused=value;
            applyHold();
        }
        synchronized void focus(boolean value) {
            if(stopped || current!=this || focusHold==value)return;
            focusHold=value;
            if(!paused)applyHold();
        }
        private void applyHold() {
            // Only signal the live native child identified over the private pipe.
            if(!stopped && worker>0 && proc!=null && proc.isAlive())host.hold(worker,paused || focusHold);
            notifyAll();
        }
        void pause(){change(true);}
        void resume(){change(false);}
        synchronized boolean active() throws InterruptedException {
            while((paused || focusHold) && current==this && !stopped)wait();
            return !stopped && !closed && current==this;
        }
        void stop(){
            stopped=true;
            shut(stream);
            Process p=proc;
            if(p!=null)p.destroyForcibly();
            resume();
        }
        void pump(Body input) {
            try(OutputStream out=proc.getOutputStream()){
                byte[] block=new byte[32768];
                int n;
                while(active() && (n=input.read(block))>=0){
                    bytes+=n; queued=n;
                    out.write(block,0,n);
                    queued=0;
                }
                if(!stopped && current==this)send("DSCO",new byte[]{0});
            }catch(Exception e) {
                if(!stopped && current==this) {host.trace("Stream "+e.getClass().getSimpleName());proc.destroyForcibly();}
            }finally{shut(stream);}
        }
        @Override public void run(){
            boolean acquired=false;
            String failure="Stream ended early. Check "+server.label+" and Wi-Fi.";
            try {
                if(stopped || current!=this)return;
                stream.connect(new InetSocketAddress(control.getInetAddress(),port),5000);
                stream.setSoTimeout(15000);
                stream.setReceiveBufferSize(1024*1024);
                stream.getOutputStream().write(request);
                Body data=new Body(new BufferedInputStream(stream.getInputStream(),131072));
                send("RESP",data.header.getBytes(US_ASCII));
                if(paused)status("STMl",0);
                if(!active())return;
                int jack=host.acquire();
                if(jack<=0){failure="Check the playback route and audio focus.";throw new IOException();}
                acquired=true;
                if(!active())return;
                ProcessBuilder command=new ProcessBuilder(renderer,"stream",fmt.type,""+fmt.hz,""+fmt.bits,""+jack);
                host.configure(command,jack);
                proc=command.redirectErrorStream(true).start();
                if(stopped || current!=this)return;
                Thread feeder=new Thread(()->pump(data),"Network audio");
                feeder.start();
                String done=null;
                int rate=0;
                try(BufferedReader reader=new BufferedReader(new InputStreamReader(proc.getInputStream(),US_ASCII))){
                    String result;
                    while((result=reader.readLine())!=null && current==this && !stopped) {
                        String[] parts=result.split(" ");
                        switch(parts[0]){
                            case "INFO" -> {rate=Integer.parseInt(parts[2]);host.event(result);}
                            case "OPEN","SHARED","USB" -> {
                                if(rate!=Integer.parseInt(parts[2]) || jack!=Integer.parseInt(parts[4])) throw new IOException();
                                synchronized(this){
                                    worker=Integer.parseInt(parts[5]);
                                    open=true;
                                    if(paused || focusHold)applyHold();
                                }
                                status("STMs",0);
                                host.event(result);
                            }
                            case "TIME" -> {elapsed=(int)(Long.parseLong(parts[1])*1000/rate);host.event(result);}
                            case "HOLD","RESUMED" -> {host.trace(result);host.event(result);}
                            case "SHA256","USBPROOF","USBDSP","UACTRACE","UACCLOCK","UACRATE","UACFAULT","UACFEEDBACK","UACTIMING","UACPROGRESS" -> host.event(result);
                            case "DONE" -> done=result;
                            case "ERROR" -> {failure=result.substring(6);host.trace(failure);}
                        }
                    }
                }
                if(stopped || current!=this)return;
                if(proc.waitFor()!=0 || done==null || !open) throw new IOException();
                open=false;
                host.event(done);
                status("STMd",0);
                if(current==this)status("STMu",0);
            }catch(Exception e){
                if(!stopped && current==this && !closed){
                    host.trace("Playback "+e.getClass().getSimpleName());
                    host.status(failure);
                    try{status("STMn",0);}catch(IOException ignored){shut(control);}
                }
            }finally{
                stop();
                open=false;
                if(acquired)host.released();
            }
        }
    }
}
