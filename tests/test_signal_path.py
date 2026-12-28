"""Check the sample comparison independently of Android and of a live DAC."""
import pathlib
import subprocess
import tempfile
import unittest


class SignalPathChecks(unittest.TestCase):
    def test_receipt_scope_and_matching(self):
        with tempfile.TemporaryDirectory() as tmp:
            test = pathlib.Path(tmp) / "ReceiptChecks.java"
            test.write_text("""
package dev.routelab.direct;
import java.util.HashMap;

class ReceiptChecks {
    static final String pcm="a".repeat(64), wide="b".repeat(64), packed="c".repeat(64);
    static UsbReceipt read(String type,String payload,int bits,int slot,String done) {
        return UsbReceipt.capture("record",type+" 48000 1440000 242048 30256 0 "+payload,
                done.split(" "),bits==16?pcm:wide,48000,bits,0,slot);
    }
    public static void main(String[] args) {
        HashMap<String,Object> ref=new HashMap<>();
        ref.put("rate",48000);ref.put("frames",1440000L);ref.put("channels",2);
        ref.put("sourceBits",16);ref.put("usbBytes",11520000);ref.put("nonZeroSamples",100);
        ref.put("ffmpegMatches",true);ref.put("flacMd5Verified",true);
        ref.put("sha256",pcm);ref.put("usb24Sha256",packed);ref.put("usbSha256",wide);
        ref.put("crc32","12345678");ref.put("usbCrc32","87654321");
        String done="DONE 1440000 12345678 1440000 0";
        UsbReceipt good=read("USBPROOF",wide,16,32,done);
        assert good.matches(ref::get);
        assert read("USBPROOF",pcm,16,16,done).matches(ref::get);
        assert read("USBPROOF",packed,16,24,done).matches(ref::get);
        assert read("USBPROOF",wide,24,32,done.replace("12345678","87654321")).matches(ref::get);
        assert !read("USBDSP",wide,16,32,done).matches(ref::get);
        assert !read("USBPROOF",pcm,16,32,done).matches(ref::get);
        assert !read("USBPROOF",wide,16,32,done+"1").matches(ref::get);
        assert !read("USBPROOF",wide,16,32,done.replace("1440000","240000")).matches(ref::get);
        for(String field:ref.keySet()){
            if(field.equals("usb24Sha256") || field.equals("usbCrc32"))continue;
            Object old=ref.put(field,0);
            assert !good.matches(ref::get):field;
            ref.put(field,old);
        }
        ref.put("scope","excerpt");
        assert !good.matches(ref::get);
    }
}
""")
            subprocess.run(["javac", "-d", tmp,
                "app/src/main/java/dev/routelab/direct/UsbReceipt.java", test], check=True)
            subprocess.run(["java", "-ea", "-cp", tmp, "dev.routelab.direct.ReceiptChecks"], check=True)
