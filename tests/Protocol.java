package dev.routelab.direct;
import java.io.*;
import java.nio.charset.StandardCharsets;
public final class Protocol {
    static byte[] input(String header,String payload)throws Exception{
        var body=new SlimClient.Body(new ByteArrayInputStream(("HTTP/1.1 200 OK\r\n"+header+"\r\n\r\n"+payload).getBytes(StandardCharsets.US_ASCII)));
        return body.readAllBytes();
    }
    public static void main(String[] args)throws Exception{
        assert new String(input("Transfer-Encoding: chunked","1\r\nx\r\n2\r\nyz\r\n0\r\n\r\n")).equals("xyz");
        assert new String(input("Content-Length: 2","123")).equals("12");
        try{input("Content-Length: 15","123");throw new AssertionError();}catch(EOFException expected){}
        byte[] frame=new byte[28];
        frame[6]='p';frame[7]='2';frame[8]='9';frame[9]='2';frame[10]='0';
        var f=new SlimClient.Format(frame);
        assert f.hz==96000 && f.bits==24 && f.type.equals("be");
        frame[9]='1';
        try{new SlimClient.Format(frame);throw new AssertionError();}catch(IOException expected){}
    }
}
