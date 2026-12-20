package com.clearos.ultra;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart: bring internet blocking back (if the user left it on) and keep install watching scheduled. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent intent){
        String a=intent==null?null:intent.getAction();
        if(!Intent.ACTION_BOOT_COMPLETED.equals(a)&&!Intent.ACTION_MY_PACKAGE_REPLACED.equals(a))return;
        try{InstallWatchService.ensure(c);}catch(Exception ignored){}
        if(Firewall.enabled(c))Firewall.apply(c);
    }
}
