package com.adam.ghosttablet

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

/** Optional Android Home role. No device-owner, lock-task or boot-time activity takeover. */
internal object GhostHome {
    fun isHomeIntent(intent:Intent)=intent.action==Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)

    fun isDefault(context:Context):Boolean = try {
        if(Build.VERSION.SDK_INT>=29) {
            val roles=context.getSystemService(RoleManager::class.java)
            if(roles!=null && roles.isRoleAvailable(RoleManager.ROLE_HOME))roles.isRoleHeld(RoleManager.ROLE_HOME)
            else resolvedHome(context)
        }else resolvedHome(context)
    }catch(_:Exception){false}

    @Suppress("DEPRECATION")
    private fun resolvedHome(context:Context)=context.packageManager.resolveActivity(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),PackageManager.MATCH_DEFAULT_ONLY
    )?.activityInfo?.packageName==context.packageName

    fun status(context:Context)=if(isDefault(context))"Ghost is your main Home screen" else "Ghost is not your default Home app"

    fun request(activity:Activity) {
        if(isDefault(activity)){message(activity,"Ghost is already your Home app");return}
        if(Build.VERSION.SDK_INT>=29) {
            try {
                val roles=activity.getSystemService(RoleManager::class.java)
                if(roles!=null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    activity.startActivity(roles.createRequestRoleIntent(RoleManager.ROLE_HOME));return
                }
            }catch(_:Exception){ /* Some manufacturers only expose the settings chooser. */ }
        }
        homeSettings(activity)
    }

    fun homeSettings(activity:Activity)=openFirst(activity,listOf(
        Intent(Settings.ACTION_HOME_SETTINGS),Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),Intent(Settings.ACTION_SETTINGS)))

    private fun openFirst(activity:Activity,intents:List<Intent>) {
        for(intent in intents)try {activity.startActivity(intent);return}catch(_:Exception){ }
        message(activity,"Open tablet Settings → Apps → Choose default apps → Home app")
    }

    /** Recovery stays available to a shared tablet user; Ghost's own settings retain their PIN. */
    fun controls(activity:Activity) {
        AlertDialog.Builder(activity).setTitle("Tablet controls")
            .setItems(arrayOf("Open an installed app","Android settings","Change Home app / return to One UI Home")) {_,which->
                when(which){0->apps(activity);1->openFirst(activity,listOf(Intent(Settings.ACTION_SETTINGS)));2->homeSettings(activity)}
            }.setNegativeButton("Close",null).show()
    }

    @Suppress("DEPRECATION")
    private fun apps(activity:Activity) {
        val pm=activity.packageManager
        val entries=pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
            .filter {it.activityInfo.packageName!=activity.packageName && it.activityInfo.exported && it.activityInfo.enabled}
            .distinctBy {it.activityInfo.packageName to it.activityInfo.name}
            .sortedBy {it.loadLabel(pm).toString().lowercase(java.util.Locale.ROOT)}
        if(entries.isEmpty()){message(activity,"No other launchable apps are available");return}
        val labels=entries.map {it.loadLabel(pm).toString()}
        val duplicates=labels.groupingBy {it}.eachCount()
        AlertDialog.Builder(activity).setTitle("Apps")
            .setItems(entries.mapIndexed {i,item->if(duplicates[labels[i]]!!>1)"${labels[i]} (${item.activityInfo.packageName})" else labels[i]}.toTypedArray()) {_,which->
                val info=entries[which].activityInfo
                try {activity.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(info.packageName,info.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))}
                catch(_:Exception){message(activity,"That app couldn't open. Try Android settings.")}
            }.setNegativeButton("Back",{_,_->controls(activity)}).show()
    }

    private fun message(context:Context,text:String)=Toast.makeText(context,text,Toast.LENGTH_LONG).show()
}
