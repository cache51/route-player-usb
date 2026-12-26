package dev.routelab.direct;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

/**
 * Make a real USB playback session visible to Samsung's audio activity
 * monitor during app launches. Only a fixed block of zeros is supplied to
 * Android. Music, DAC timing, volume and audio focus stay with USB Direct.
 */
final class SamsungUsbPlayback {
    private AudioTrack track;

    String update(AudioManager audio, boolean active) {
        if(active==(track!=null))return null;
        if(!active){
            track.release();
            track=null;
            return "SAMSUNG Playback indicator released";
        }
        AudioTrack candidate=null;
        try {
            AudioDeviceInfo speaker=null;
            for(AudioDeviceInfo output:audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)){
                if(output.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER){speaker=output;break;}
            }
            if(speaker==null)return "SAMSUNG No built-in speaker for playback indicator";
            short[] silence=new short[4800];
            candidate=new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(48000)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(silence.length*2).build();
            if(!candidate.setPreferredDevice(speaker) ||
                    candidate.write(silence,0,silence.length)!=silence.length ||
                    candidate.setLoopPoints(0,silence.length,-1)!=AudioTrack.SUCCESS)
                return "SAMSUNG Playback indicator unavailable";
            candidate.play();
            track=candidate;
            return "SAMSUNG Silent playback indicator active";
        } catch(RuntimeException unavailable){
            // A phone may not allow concurrent output. Leave USB streaming.
            return "SAMSUNG Playback indicator unavailable "+unavailable.getClass().getSimpleName();
        } finally {
            if(candidate!=null && candidate!=track)candidate.release();
        }
    }
}
