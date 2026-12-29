package dev.routelab.direct;

import android.content.SharedPreferences;
import android.os.Build;
import java.util.Locale;

/** Read-only presentation of the confirmed route. Never infer output from source metadata. */
final class SignalPath {
    record Stage(int icon,String title,String subtitle,String explanation){}
    final Stage source,player,eq,output,endpoint;
    final String status,headline,note,diagnostics;
    final int badge;
    final boolean verified,compare,eqActive,eqBypassed;

    SignalPath(Playback p,SharedPreferences prefs){
        Playback.Item item=p.item;
        UsbReceipt last=p.receipt();
        boolean completed=last!=null;
        boolean armed=p.usb.armed, ready=p.usb.validated, failed=armed&&!p.usb.problem.isEmpty();
        boolean network=p.receiver!=null, silent=p.silentSource(), live=p.usbLive();
        boolean diagnostic=p.usb.checking || p.testing || silent && !p.loading;
        boolean active=p.opened(), usbMusic=armed && !diagnostic;
        boolean configured=prefs.getBoolean("enabled",false);
        boolean processed=completed?last.processed:armed && configured && (usbMusic || !p.playing);
        eqActive=processed;
        eqBypassed=!processed && (completed || live && !diagnostic);
        boolean known=completed || active || !network && !p.loading;
        String server=p.serverType().label;
        String rate=Playback.khz(item.rate)+" kHz";
        String input=item.codec+" · "+item.bits+"-bit / "+rate+" · Stereo";
        String outputRate=Playback.khz(p.outputRate)+" kHz";
        verified=completed && last.verified;
        compare=completed && last.comparable && !verified;

        String origin=p.usb.checking?"USB check":p.testing?"Rate test":network?server+" source":
                p.loading?"Local file":silent?"Silent reference":"Local file";
        String sourceInfo=diagnostic?"A silent signal checks the route without playing music.":
                network?p.serverType().title+" · "+p.server()+"\nZone · "+p.zoneName()+"\nSlimProto over the local network, unencrypted.":
                p.loading?"Reading the file format.":item.name;
        source=new Stage(R.drawable.path_source,origin,p.loading?"Reading format…":
                known?input:p.playing?"Receiving audio…":"Waiting for music",sourceInfo);
        String transport=network && !diagnostic?"Squeezebox":"Local";
        String stream=active||completed?"PCM at "+rate:p.loading?"Loading":
                p.playing?"Opening output":network?"Waiting for stream":"Ready";
        player=new Stage(R.drawable.path_pcm,"Route Player USB",transport+" · "+stream,
                (known && item.codec.equals("FLAC")?"Route Player decodes FLAC to stereo PCM at the source rate. ":
                "Route Player sends stereo PCM to the selected output. ")+
                (network && !diagnostic?"Control playback in "+server+".":"Use the controls on the player."));

        String eqLabel,eqInfo;
        if(!armed){
            eqLabel="USB Direct only";
            eqInfo="The equalizer only processes music sent through USB Direct.";
        }else if(diagnostic && (p.playing || p.testing || p.usb.checking)){
            eqLabel="Bypassed for silence";
            eqInfo="Silent checks always skip the filters. EQ is "+(configured?"on":"off")+" for USB music.";
        }else if(completed){
            eqLabel=processed?"Used on this track":"Bypassed";
            eqInfo=(processed?"EQ processed part or all of this track. ":"The full transfer skipped EQ. ")+
                    "EQ is now "+(configured?"on.":"off.");
        }else if(processed){
            boolean b=prefs.getBoolean("b",false);
            String saved=prefs.getString(b?EqSession.B:EqSession.A,null);
            eqLabel=preset(saved,b);
            eqInfo="Preset "+(b?"B":"A")+" · "+(saved==null || saved.contains("# Auto headroom")?"Automatic headroom":"Manual preamp")+
                    (prefs.getBoolean("match",false)?" · Level matching":"")+". Filters and gain apply before USB output.";
        }else{
            eqLabel="Bypassed";
            eqInfo="Music skips the EQ filters and gain adjustment. The server can still process audio before sending it.";
        }
        eq=new Stage(R.drawable.path_eq,"Parametric EQ",eqLabel,eqInfo);

        String model=Build.MODEL;
        if(armed){
            String dac=p.usb.productName();
            String slots=outputRate+" · "+p.containerBits+"-bit slots"+(p.usbClass.isEmpty()?"":" · "+p.usbClass);
            String route=failed?"Unavailable":live || completed?slots:ready?"USB Direct ready":
                    p.usb.checking?"Checking DAC…":dac.isEmpty()?"Waiting for DAC":"Waiting for access";
            String detail=failed?p.usb.problem:"USB Direct bypasses the Android mixer. Use the DAC’s volume control.";
            if((live||completed) && !processed && p.containerBits>item.bits)
                detail+=" Each "+item.bits+"-bit sample is padded with zeros to fit the "+p.containerBits+"-bit slot.";
            output=new Stage(R.drawable.path_usb,"USB output",route,detail);
            endpoint=new Stage(R.drawable.path_chip,failed||dac.isEmpty()?"External USB DAC":dac,
                    failed?"Check USB access":dac.isEmpty()?"Connect over USB":p.usb.familiar()?"Known USB DAC":"External USB DAC",
                    failed?p.usb.problem:dac.isEmpty()?"Connect a USB audio device and allow Route Player access.":
                    model+" · "+p.usb.label()+"\nThe player can check USB transfers. Processing inside the DAC and its analog output are outside that check.");
        }else{
            boolean sony=Playback.SONY;
            output=new Stage(R.drawable.path_audio,sony?"Walkman Direct":"Android shared",
                    active?outputRate+" · "+p.sampleFormat+(sony?"":" input"):"No active output",
                    sony?"Wired headphones and the source rate are required. Android cannot verify Sony’s internal DSP.":
                    "AAudio reports the app’s input rate. Android, Bluetooth or the device can process or resample it. Float conversion may round 32-bit audio.");
            endpoint=new Stage(R.drawable.path_chip,model,p.routeLabel(),
                    sony?"The internal Walkman path uses a wired headphone output. Its analog output cannot be verified here.":
                    "Android selects the media output. Use USB Direct to bypass the system mixer with an external DAC.");
        }

        String state,heading,body;
        if(failed){
            state="Waiting";heading="USB Direct is still on";body=p.usb.problem;
        }else if(verified){
            state="Verified";heading="USB checksum matched";
            body=String.format(Locale.US,"All %,d stereo frames matched the reference at the USB output.",last.frames);
        }else if(completed){
            state="Last play";
            heading=processed?"EQ changed the samples":compare?"EQ bypassed":"Incomplete check";
            body=processed?"This transfer included EQ processing. Replay with EQ off to check the source.":
                    compare?"This track hasn’t been compared with the source. Open its full-track JSON from usb_reference.py to check both hashes.":
                    "A full track without underruns is required to compare samples.";
        }else if(p.testing || p.usb.checking || silent && active){
            state="Test";heading="Silent check";body="This checks the audio route. Music has not been verified.";
        }else if(armed && !ready){
            state="Setup";heading="Waiting for USB";body="Connect a DAC and allow access if asked. USB Direct stays on while you switch DACs.";
        }else if(!active){
            state=p.loading?"Loading":p.playing?"Opening":ready?"Ready":"Idle";
            heading=ready?"USB Direct ready":"No active output";
            body=ready?"The DAC passed the silent check. Start music to see the active path.":
                    network?"Start playback in "+server+" to see the active path.":
                    "Play a file or start a Roon or LMS zone to see the active output.";
        }else if(live){
            state=p.networkPaused?"Paused":processed?"EQ on":"USB Direct";
            heading=processed?"EQ changes the samples":"EQ bypassed";
            body=processed?"Parametric EQ processes the music before USB output. Playback is no longer bit-perfect.":
                    "Route Player skips EQ. The USB samples haven’t been checked against the source.";
        }else{
            state=p.networkPaused?"Paused":p.direct?"Walkman":"Shared";
            heading=p.direct?"Wired direct output":"Android shared output";
            body=p.direct?"The output uses the source rate. Sony’s internal processing is outside this check.":
                    "The displayed rate is the input to Android. The final output may differ.";
        }
        status=state;headline=heading;note=body;
        badge=verified?R.drawable.path_check:processed && (live || completed)?R.drawable.path_eq:output.icon();
        String test=p.lastTest.isEmpty()?"Test 8 rates plays four seconds of silence at each input rate.":p.lastTest;
        diagnostics=(active?"Output #"+p.output+" · "+p.sampleFormat+" · "+outputRate+"\n":"")+
                (p.message.isEmpty()?"":p.message+"\n")+
                (p.proof.isEmpty()?"":(armed && !completed && !p.proof.contains("Local file") && !p.proof.contains(" stream · ")?"Silent check\n":"")+p.proof)+
                "Last complete silent test\n"+test+"\n\nRoute Player "+BuildConfig.VERSION_NAME+
                " ("+BuildConfig.VERSION_CODE+") · "+model+" · Android "+Build.VERSION.RELEASE;
    }

    // Read the label without parsing arbitrary-length filters or running DSP on the UI thread.
    private static String preset(String saved,boolean b){
        if(saved==null)return Peq.FACTORY[b?4:5];
        int i=saved.indexOf("# Name: ");
        if(i<0)return "Custom";
        int end=saved.indexOf('\n',i);
        return saved.substring(i+8,end<0?saved.length():end);
    }
}
