package com.adam.ghosttablet

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager

/** A view of the same preferences and permissions used elsewhere, not a second policy store. */
internal object PrivacyCentre {
    fun build(ctx:Context,onBack:()->Unit,onWakeChanged:(Boolean)->Unit,
              stopSession:()->Unit,cameraActive:()->Boolean,managePermissions:()->Unit,
              manageNotifications:()->Unit,manageProfiles:()->Unit):SettingsPage {
        fun allowed(permission:String)=ctx.checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED
        fun status(permission:String)=if(allowed(permission))"Allowed by Android" else "Not allowed by Android"
        val page=SettingsPage(ctx,"Privacy Centre",onBack)
        page.section("Microphone & conversation", "Permissions show what Android allows, not whether a microphone is recording. Turning off hands-free does not end an existing conversation.") {
            info(R.drawable.ic_mic,"Microphone permission"){status(Manifest.permission.RECORD_AUDIO)}
            info(R.drawable.ic_mic,"Conversation"){if(LiveSession.current!=null)"Session open" else "No live session"}
            toggle(R.drawable.ic_mic,"Hands-free wake word", "Listen locally for Hey Ghost when permitted; conversation audio uses your configured AI provider",
                isOn={Prefs.wakeWord(ctx)},onChange=onWakeChanged)
            link(R.drawable.ic_mic,"End current conversation and camera",{"Hands-free can resume if enabled"}) {stopSession();page.refresh()}
            link(R.drawable.ic_settings,"Manage Android permissions",{"Allow or revoke microphone, camera and other access"},managePermissions)
        }
        page.section("Camera", "Live camera sharing is separate from face recognition. When you deliberately show Ghost the camera, frames go to the conversation provider.") {
            info(R.drawable.ic_camera,"Camera permission"){status(Manifest.permission.CAMERA)}
            info(R.drawable.ic_camera,"Conversation camera"){if(cameraActive())"Open" else "Closed"}
            toggle(R.drawable.ic_camera,"Wake hub when someone walks up", "Front-camera presence detection while the hub is visible; changes apply when you return to the hub",
                isOn={HubPrefs.presence(ctx)}){HubPrefs.setPresence(ctx,it)}
            toggle(R.drawable.ic_camera,"Recognise faces on the hub", "Face crops go to Ghost Server for matching when presence detection and camera access are available",
                isOn={HubPrefs.recognise(ctx)}){HubPrefs.setRecognise(ctx,it)}
        }
        page.section("Recognition", "Optional voice matching sends short conversation clips to Ghost Server. It saves voice prints, not recordings. Matching personalises replies and cannot unlock or approve anything.") {
            toggle(R.drawable.ic_mic,"Recognise household voices", "Turning this off stops new matching clips; saved profiles remain on the server",
                isOn={VoiceIdSettings.enabled(ctx)}){VoiceIdSettings.setEnabled(ctx,it)}
            link(R.drawable.ic_server,"Manage saved profiles on Ghost Server",{"Owner sign-in required; review people and remove profiles"},manageProfiles)
        }
        page.section("Shared tablet privacy", "The hub is shared. Its Settings lock does not prevent conversation or hands-free listening. Face and voice matches are personalisation, not proof of identity. Use the server dashboard to review household profiles.") {
            link(R.drawable.ic_settings,"Review Android access",{"Camera, microphone and notification access"},managePermissions)
        }
        page.section("Data & connection", "Conversations use the configured AI provider. Ghost Server and away mode can retain conversation history and memories. Turning a feature off does not erase existing data or backups.") {
            info(R.drawable.ic_server,"Ghost Server connection"){
                val server=Prefs.server(ctx) // loads the existing certificate pin
                PrivacyLinks.transport(server,Tls.on(),Prefs.isPaired(ctx))
            }
            link(R.drawable.ic_server,"Review server data and settings",{"Open the paired server dashboard without sharing a device key"},manageProfiles)
        }
        val refresh=object:Runnable {
            override fun run(){if(page.root.isAttachedToWindow && page.root.hasWindowFocus()){
                page.refresh();page.root.postDelayed(this,1000)
            }}
        }
        val focus=android.view.ViewTreeObserver.OnWindowFocusChangeListener {focused ->
            page.root.removeCallbacks(refresh)
            if(focused)page.root.post(refresh)
        }
        page.root.addOnAttachStateChangeListener(object:android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v:android.view.View){
                v.viewTreeObserver.addOnWindowFocusChangeListener(focus)
                v.removeCallbacks(refresh);if(v.hasWindowFocus())v.post(refresh)
            }
            override fun onViewDetachedFromWindow(v:android.view.View){
                v.removeCallbacks(refresh)
                if(v.viewTreeObserver.isAlive)v.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
            }
        })
        return page
    }
}

