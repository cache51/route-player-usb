package dev.routelab.direct;

import java.util.function.Function;

/** Comparison of a single finished transfer with a whole-track tools/usb_reference.py record.
 * This checks sample identity, not clock stability, internal DAC processing or analog output. */
final class UsbReceipt {
    final String proof, decoded, payload, crc;
    final int rate, bits, slot;
    final long frames;
    final boolean processed, comparable;
    boolean verified;

    private UsbReceipt(String proof, String[] usb, String[] done, String digest,
                       int rate, int bits, long declared, int slot) {
        this.proof=proof;
        this.rate=rate;
        this.bits=bits;
        this.slot=slot;
        decoded=digest;
        payload=usb[6];
        crc=done[2];
        frames=Long.parseLong(done[1]);
        processed=usb[0].equals("USBDSP");
        comparable=usb[0].equals("USBPROOF") && frames>0 && (declared==0 || declared==frames)
                && done[3].equals(done[1]) && done[4].equals("0")
                && usb[1].equals(Integer.toString(rate)) && usb[2].equals(done[1])
                && width(bits) && width(slot) && slot>=bits
                && payload.matches("[a-f0-9]{64}") && decoded.matches("[a-f0-9]{64}");
    }

    static UsbReceipt capture(String proof,String record,String[] done,String digest,
                              int rate,int bits,long declared,int slot) {
        String[] usb=record.split(" ");
        if(usb.length!=7 || done.length!=5 || digest==null || !done[0].equals("DONE"))return null;
        try { return new UsbReceipt(proof,usb,done,digest,rate,bits,declared,slot); }
        catch(NumberFormatException invalid){ return null; }
    }

    private static boolean width(int bits){return bits==16 || bits==24 || bits==32;}
    private static long number(Object value){
        return value instanceof Integer || value instanceof Long ? ((Number)value).longValue() : -1;
    }

    boolean matches(Function<String,Object> ref){
        long source=number(ref.apply("sourceBits"));
        long nonzero=number(ref.apply("nonZeroSamples"));
        if(!comparable || ref.apply("scope")!=null || ref.apply("startFrame")!=null
                || !Boolean.TRUE.equals(ref.apply("ffmpegMatches")) || !Boolean.TRUE.equals(ref.apply("flacMd5Verified"))
                || number(ref.apply("channels"))!=2 || number(ref.apply("rate"))!=rate
                || number(ref.apply("frames"))!=frames || number(ref.apply("usbBytes"))!=8*frames
                || nonzero<=0 || nonzero>2*frames || source>bits || !width((int)source))return false;
        boolean widened=source==16 && bits>16;
        String key=slot==16?"sha256":slot==24?"usb24Sha256":"usbSha256";
        return decoded.equals(ref.apply(widened?"usbSha256":"sha256"))
                && crc.equals(ref.apply(widened?"usbCrc32":"crc32"))
                && payload.equals(ref.apply(key));
    }
}
