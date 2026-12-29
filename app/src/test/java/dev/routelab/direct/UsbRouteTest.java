package dev.routelab.direct;

import android.app.PendingIntent;
import android.content.*;
import android.hardware.usb.*;
import android.net.LocalServerSocket;
import android.os.Handler;
import android.util.Log;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import org.junit.*;
import org.mockito.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** Exercise the real USB route with a controllable Android host and main queue. */
public class UsbRouteTest {
    private final Context context=mock(Context.class);
    private final Handler main=mock(Handler.class);
    private final UsbManager host=mock(UsbManager.class);
    private final Map<String,UsbDevice> devices=new HashMap<>();
    private final Set<String> models=new HashSet<>();
    private final List<String> tokens=new ArrayList<>();
    private final Runnable checking=mock(Runnable.class),lost=mock(Runnable.class);
    private BroadcastReceiver receiver;
    private Runnable scheduled;
    private UsbRoute route;
    private MockedStatic<Log> log;
    private MockedStatic<PendingIntent> pending;
    private MockedConstruction<LocalServerSocket> sockets;
    private MockedConstruction<IntentFilter> filters;
    private MockedConstruction<Intent> intents;

    // Capture the API 26–32 mock registration. No framework receiver is installed here.
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Before public void setup() throws Exception {
        log=mockStatic(Log.class);
        filters=mockConstruction(IntentFilter.class);
        intents=mockConstruction(Intent.class,withSettings().defaultAnswer(RETURNS_SELF),(intent,creation)->{
            doAnswer(call->{tokens.add(call.getArgument(1));return intent;})
                    .when(intent).putExtra(eq("request"),anyString());
        });
        pending=mockStatic(PendingIntent.class);
        PendingIntent callback=mock(PendingIntent.class);
        pending.when(()->PendingIntent.getBroadcast(eq(context),anyInt(),any(),anyInt())).thenReturn(callback);
        sockets=mockConstruction(LocalServerSocket.class,(socket,creation)->{
            CountDownLatch close=new CountDownLatch(1);
            when(socket.accept()).thenAnswer(call->{close.await();throw new IOException();});
            doAnswer(call->{close.countDown();return null;}).when(socket).close();
        });
        SharedPreferences prefs=mock(SharedPreferences.class);
        SharedPreferences.Editor editor=mock(SharedPreferences.Editor.class);
        when(context.getSharedPreferences(anyString(),anyInt())).thenReturn(prefs);
        when(prefs.getBoolean(anyString(),eq(false))).thenAnswer(call->models.contains(call.getArgument(0)));
        when(prefs.edit()).thenReturn(editor);
        when(editor.putBoolean(anyString(),eq(true))).thenAnswer(call->{models.add(call.getArgument(0));return editor;});
        when(context.getSystemService(UsbManager.class)).thenReturn(host);
        when(host.getDeviceList()).thenAnswer(call->new HashMap<>(devices));
        doAnswer(call->{receiver=call.getArgument(0);return null;})
                .when(context).registerReceiver(any(),any(),anyString(),eq(main));
        doAnswer(call->{scheduled=call.getArgument(0);return true;}).when(main).postDelayed(any(),anyLong());
        doAnswer(call->{if(scheduled==call.getArgument(0))scheduled=null;return null;}).when(main).removeCallbacks(any());
        route=new UsbRoute(context,main,checking,lost,()->{});
    }
    @After public void teardown(){
        if(route!=null)route.close();
        for(AutoCloseable mock:new AutoCloseable[]{sockets,intents,filters,pending,log}){
            if(mock!=null)try{mock.close();}catch(Exception e){throw new AssertionError(e);}
        }
    }
    private UsbDevice plug(int product,boolean permitted){
        UsbDevice d=mock(UsbDevice.class);
        UsbInterface stream=mock(UsbInterface.class);
        UsbEndpoint output=mock(UsbEndpoint.class);
        when(d.getVendorId()).thenReturn(1);
        when(d.getProductId()).thenReturn(product);
        when(d.getInterfaceCount()).thenReturn(1);
        when(d.getInterface(0)).thenReturn(stream);
        when(stream.getInterfaceClass()).thenReturn(1);
        when(stream.getInterfaceSubclass()).thenReturn(2);
        when(stream.getEndpointCount()).thenReturn(1);
        when(stream.getEndpoint(0)).thenReturn(output);
        when(output.getType()).thenReturn(UsbConstants.USB_ENDPOINT_XFER_ISOC);
        when(host.hasPermission(d)).thenReturn(permitted);
        devices.put(""+product,d);
        return d;
    }
    private void detach(UsbDevice d){
        devices.remove(""+d.getProductId());
        Intent event=mock(Intent.class);
        when(event.getAction()).thenReturn(UsbManager.ACTION_USB_DEVICE_DETACHED);
        when(event.getParcelableExtra(UsbManager.EXTRA_DEVICE)).thenReturn(d);
        receiver.onReceive(context,event);
    }
    private void reply(int number){
        Intent event=mock(Intent.class);
        when(event.getAction()).thenReturn(UsbRoute.ACTION);
        when(event.getStringExtra("request")).thenReturn(tokens.get(number));
        receiver.onReceive(context,event);
    }
    private void tick(){
        assertNotNull(scheduled);
        scheduled.run();
    }
    @Test public void nameFollowsLiveDeviceEvenWhenUsbIdsMatch(){
        UsbDevice first=plug(12,true);
        when(first.getManufacturerName()).thenReturn("Questyle");
        when(first.getProductName()).thenReturn(" M18i ");
        route.arm("");
        assertEquals("Questyle M18i",route.productName());
        route.checked();
        detach(first);
        assertEquals("",route.productName());
        UsbDevice second=plug(12,true);
        when(second.getManufacturerName()).thenReturn("QUESTYLE");
        when(second.getProductName()).thenReturn("Questyle Sigma");
        tick();
        assertTrue(route.familiar());
        assertEquals("Questyle Sigma",route.productName());
        route.checked();
        assertEquals("Questyle Sigma",route.productName());
        route.off();
        assertEquals("",route.productName());
    }
    @Test public void missingOrGenericNamesRemainIdentifiable(){
        UsbDevice d=plug(12,true);
        route.arm("");
        assertEquals("USB DAC · 0001:000c",route.productName());
        when(d.getManufacturerName()).thenReturn(" iFi ");
        when(d.getProductName()).thenReturn("USB DAC");
        assertEquals("iFi · 0001:000c",route.productName());
        when(d.getProductName()).thenReturn(" iDSD\nGR 2 ");
        assertEquals("iFi iDSD GR 2",route.productName());
    }
    @Test public void rememberedModelStillNeedsCurrentGrant(){
        UsbDevice a=plug(12,true);
        route.arm("server");
        assertFalse(route.familiar());
        assertTrue(models.isEmpty());
        route.checked();
        String first=route.port();
        detach(a);
        assertTrue(route.armed);
        assertEquals("server",route.autoServer);
        assertEquals(0,route.route());
        assertNull(route.port());
        verify(lost).run();
        UsbDevice b=plug(13,true);
        tick();
        assertFalse(route.familiar());
        assertTrue(route.checking);
        assertNotEquals(first,route.port());
        route.checked();
        detach(b);
        UsbDevice returning=plug(12,true);
        tick();
        assertTrue(route.familiar());
        assertTrue(route.checking);
        assertFalse(route.validated);
        verify(host,never()).requestPermission(any(UsbDevice.class),any());
        route.checked();
        detach(returning);
        plug(12,false);
        tick();tick();
        verify(host).requestPermission(any(UsbDevice.class),any());
        assertTrue(route.familiar());
        assertEquals(0,route.route());
        verify(checking,times(3)).run();
    }
    @Test public void denialAndRetryIgnoreOldReplies(){
        UsbDevice a=plug(4,false);
        route.arm("");tick();
        detach(a);
        UsbDevice b=plug(5,false);
        tick();tick();
        reply(0);
        assertTrue(route.awaitingPermission());
        assertTrue(route.problem.isEmpty());
        reply(1);
        assertFalse(route.problem.isEmpty());
        assertNull(scheduled);
        assertTrue(route.armed);
        assertTrue(models.isEmpty());
        route.retry();
        assertTrue(route.awaitingPermission());
        when(host.hasPermission(b)).thenReturn(true);
        reply(2);
        assertTrue(route.checking);
        verify(checking).run();
        detach(b);
        route.off();
        reply(2);
        assertNull(scheduled);
        assertFalse(route.armed);
        assertEquals(0,route.route());
    }
    @Test public void routeCallbackRecoversMissedDetach(){
        UsbDevice old=plug(3,true);
        route.arm("server");
        route.checked();
        devices.clear();
        UsbDevice next=plug(4,true);
        route.recheckDevices();tick();
        assertTrue(route.armed && route.checking && !route.validated);
        assertEquals("0001:0004",route.label());
        detach(old);
        tick();
        assertTrue(route.checking);
        verify(lost).run();
        verify(checking,times(2)).run();
        route.checked();
        when(host.hasPermission(next)).thenReturn(false);
        route.recheckDevices();tick();
        assertEquals(0,route.route());
        assertFalse(route.problem.isEmpty());
        route.retry();
        verify(host).requestPermission(eq(next),any());
    }
    @Test public void failedCheckDoesNotPoisonNextSwap(){
        UsbDevice a=plug(3,true);
        UsbDevice b=plug(4,true);
        route.arm("");
        assertEquals(0,route.route());
        assertFalse(route.problem.isEmpty());
        detach(b);tick();
        assertTrue(route.checking);
        route.fail("bad clock");
        assertTrue(models.isEmpty());
        assertEquals(0,route.route());
        detach(a);
        plug(5,false);tick();
        UsbDevice target=devices.get("5");
        when(host.hasPermission(target)).thenReturn(true);
        tick();
        verify(host,never()).requestPermission(any(UsbDevice.class),any());
        assertTrue(route.checking);
        assertTrue(route.problem.isEmpty());
    }
}
