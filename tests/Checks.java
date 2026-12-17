package com.tony.assistant;

import java.util.Arrays;
import java.util.List;

/** Run with tests/run-tests.ps1. Checks the command parser and fuzzy matcher without a phone. */
public class Checks {
    static int failed = 0, passed = 0;

    static void p(String said, String expected) {
        String got = Parser.parse(said).toString();
        if (got.equals(expected)) passed++;
        else { failed++; System.out.println("FAIL: \"" + said + "\"\n   expected " + expected + "\n   got      " + got); }
    }

    static void all(String said, String expected) {
        String got = Parser.parseAll(said).toString();
        if (got.equals(expected)) passed++;
        else { failed++; System.out.println("FAIL (steps): \"" + said + "\"\n   expected " + expected + "\n   got      " + got); }
    }

    static void eq(String what, Object got, Object expected) {
        if (String.valueOf(got).equals(String.valueOf(expected))) passed++;
        else { failed++; System.out.println("FAIL: " + what + " expected " + expected + " got " + got); }
    }

    public static void main(String[] a) {
        p("open YouTube", "OPEN_APP|youtube|null|-1|-1");
        p("Hey Tony, open the camera app", "OPEN_APP|camera|null|-1|-1");
        p("launch Google Maps please", "OPEN_APP|google maps|null|-1|-1");
        p("call Amma", "CALL|amma|null|-1|-1");
        p("Tony call 9876543210", "CALL|9876543210|null|-1|-1");
        p("make a call to Ravi Kumar", "CALL|ravi kumar|null|-1|-1");
        p("send message to Ravi saying I am late", "SMS|ravi|i am late|-1|-1");
        p("text mom I will be home soon", "SMS|mom i will be home soon|null|-1|-1");
        p("tell Priya that dinner is ready", "SMS|priya|dinner is ready|-1|-1");
        p("send WhatsApp message to Ravi saying hello", "WHATSAPP|ravi|hello|-1|-1");
        p("message Kiran on WhatsApp that I reached", "WHATSAPP|kiran|i reached|-1|-1");
        p("hey Tony open WhatsApp and message to Chintu say hello", "WHATSAPP|chintu|hello|-1|-1");
        p("hi Tony open WhatsApp select Chintu chat and message hello", "WHATSAPP|chintu|hello|-1|-1");
        p("open WhatsApp and send message to Chintu saying good night", "WHATSAPP|chintu|good night|-1|-1");
        p("send hello to Chintu on WhatsApp", "WHATSAPP|chintu|hello|-1|-1");
        p("open WhatsApp and call Chintu", "WHATSAPP_CALL|chintu|null|0|-1");
        p("Tony WhatsApp call Chintu", "WHATSAPP_CALL|chintu|null|0|-1");
        p("call Chintu on WhatsApp", "WHATSAPP_CALL|chintu|null|0|-1");
        p("video call Ravi on WhatsApp", "WHATSAPP_CALL|ravi|null|1|-1");
        p("make a WhatsApp video call to Ravi", "WHATSAPP_CALL|ravi|null|1|-1");
        p("open phone and call Amma", "CALL|amma|null|-1|-1");
        p("call Chintu on speaker", "CALL|chintu|null|1|-1");
        p("call Amma on loudspeaker", "CALL|amma|null|1|-1");
        p("call 9876543210 on Airtel", "CALL|9876543210|airtel|-1|-1");
        p("call Amma using SIM 2", "CALL|amma|sim 2|-1|-1");
        p("call Ravi with the second sim", "CALL|ravi|second sim|-1|-1");
        p("call Chintu on Jio on speaker", "CALL|chintu|jio|1|-1");

        all("open WhatsApp and call Chintu on speaker", "[WHATSAPP_CALL|chintu|null|0|1]");
        all("hey Tony open WhatsApp and call Chintu", "[WHATSAPP_CALL|chintu|null|0|-1]");
        all("hi Tony open WhatsApp select Chintu chat and message hello", "[WHATSAPP|chintu|hello|-1|-1]");
        all("turn on the flashlight and call Amma", "[FLASH_ON|null|null|-1|-1, CALL|amma|null|-1|-1]");
        all("open YouTube and play Believer", "[YOUTUBE|believer|null|-1|-1]");
        all("set an alarm for 6 am then set a timer for 5 minutes and turn on wifi",
                "[ALARM|null|null|6|0, TIMER|null|null|300|-1, WIFI|null|null|-1|-1]");
        all("open camera, then turn on the flashlight", "[OPEN_APP|camera|null|-1|-1, FLASH_ON|null|null|-1|-1]");
        all("message Ravi saying buy bread and call me", "[SMS|ravi|buy bread and call me|-1|-1]");
        all("what time is it and how much battery", "[TIME|null|null|-1|-1, BATTERY|null|null|-1|-1]");
        all("call Amma", "[CALL|amma|null|-1|-1]");
        // email conversation
        p("open Gmail and compose message to Chintu", "EMAIL|chintu|null|-1|-1");
        p("send an email", "EMAIL|null|null|-1|-1");
        p("email Ravi saying meeting at 5", "EMAIL|ravi|meeting at 5|-1|-1");
        all("open Gmail and compose a mail to Priya", "[EMAIL|priya|null|-1|-1]");
        eq("spoken email", Parser.spokenEmail("ravi dot kumar at gmail dot com"), "ravi.kumar@gmail.com");
        eq("not email", Parser.spokenEmail("ravi"), null);
        // everyday life
        p("what's the weather", "WEATHER|null|null|0|-1");
        p("weather in Hyderabad tomorrow", "WEATHER|hyderabad|null|1|-1");
        p("will it rain today", "WEATHER|null|null|0|-1");
        p("hows the sky looking in Hyderabad", "WEATHER|hyderabad|null|0|-1");
        p("do I need an umbrella today", "WEATHER|null|null|0|-1");
        p("navigate to Charminar", "NAVIGATE|charminar|null|0|-1");
        all("open maps and set destination to Nagpur", "[NAVIGATE|nagpur|null|0|-1]");
        all("open Google Maps and navigate to Charminar", "[NAVIGATE|charminar|null|0|-1]");
        p("set destination to Nagpur", "NAVIGATE|nagpur|null|0|-1");
        p("go to Nagpur", "NAVIGATE|nagpur|null|0|-1");
        p("take me to the airport", "NAVIGATE|airport|null|0|-1");
        all("open maps and find petrol pump near me", "[NAVIGATE|petrol pump|null|1|-1]");
        all("open maps", "[OPEN_APP|maps|null|-1|-1]");
        p("how do I get to the railway station", "NAVIGATE|railway station|null|0|-1");
        p("find petrol pump near me", "NAVIGATE|petrol pump|null|1|-1");
        p("show me the nearest hospital", "NAVIGATE|hospital|null|1|-1");
        p("remind me to call Amma at 5 pm", "ALARM|null|call amma|17|0");
        p("remind me at 8 am to take medicine", "ALARM|null|take medicine|8|0");
        p("remind me in 10 minutes to drink water", "TIMER|null|drink water|600|-1");
        p("remind me to buy milk", "ALARM|null|buy milk|-1|-2");
        p("note buy milk and eggs", "NOTE_ADD|buy milk and eggs|null|-1|-1");
        p("remember that my car is parked on level 2", "NOTE_ADD|my car is parked on level 2|null|-1|-1");
        p("read my notes", "NOTES_READ|null|null|-1|-1");
        p("clear my notes", "NOTES_CLEAR|null|null|-1|-1");
        p("take a selfie", "CAMERA|null|null|1|-1");
        p("take a photo", "CAMERA|null|null|0|-1");
        p("click picture", "CAMERA|null|null|0|-1");
        p("click a picture", "CAMERA|null|null|0|-1");
        p("click photo", "CAMERA|null|null|0|-1");
        p("click my photo", "CAMERA|null|null|1|-1");
        p("click pic", "CAMERA|null|null|0|-1");
        p("take picture", "CAMERA|null|null|0|-1");
        p("capture a photo", "CAMERA|null|null|0|-1");
        p("open camera and click a picture", "CAMERA|null|null|0|-1");
        p("click a selfie", "CAMERA|null|null|1|-1");
        p("take a photo with the front camera", "CAMERA|null|null|1|-1");
        p("translate good morning to Hindi", "TRANSLATE|good morning|hindi|-1|-1");
        p("how do you say thank you in Telugu", "TRANSLATE|thank you|telugu|-1|-1");
        p("today's news", "NEWS|null|null|-1|-1");
        p("flip a coin", "COIN|null|null|-1|-1");
        p("roll a dice", "DICE|null|null|-1|-1");
        p("what is 25 times 4", "CALC|25 times 4 is 100.|null|-1|-1");
        p("15% of 2000", "CALC|15 percent of 2000 is 300.|null|-1|-1");
        p("100 / 8", "CALC|100 divided by 8 is 12.5.|null|-1|-1");
        p("what is twenty plus five", "CALC|20 plus 5 is 25.|null|-1|-1");
        p("square root of 144", "CALC|The square root of 144 is 12.|null|-1|-1");
        // live conversation endings
        eq("bye", Parser.isGoodbye("bye"), true);
        eq("thanks that's all", Parser.isGoodbye("thanks that's all"), true);
        eq("stop", Parser.isGoodbye("Stop"), true);
        eq("ok bye Tony", Parser.isGoodbye("ok bye Tony"), true);
        eq("not goodbye", Parser.isGoodbye("stop the music"), false);
        eq("not goodbye 2", Parser.isGoodbye("call Amma"), false);
        // information only when asked
        eq("q1", Parser.isQuestion("what is photosynthesis"), true);
        eq("q2", Parser.isQuestion("meaning of serendipity"), true);
        eq("q3", Parser.isQuestion("serendipity meaning"), true);
        eq("q4", Parser.isQuestion("tell me about Charminar"), true);
        eq("q5", Parser.isQuestion("Charminar?"), true);
        eq("not q1", Parser.isQuestion("tab Chintu"), false);
        eq("not q2", Parser.isQuestion("Chintu"), false);
        eq("not q3", Parser.isQuestion("make it bigger"), false);
        p("search cricket score in Google", "SEARCH|cricket score|null|-1|-1");
        p("google best phones in chrome", "SEARCH|best phones|null|-1|-1");
        // daily basics
        p("stop navigation", "TAP|stop navigation|null|-1|-1");
        p("stop the alarm", "CLOCK|null|null|0|-1");
        p("snooze", "CLOCK|null|null|1|-1");
        p("cancel the timer", "CLOCK|null|null|2|-1");
        p("brightness 50 percent", "BRIGHTNESS|null|null|50|-1");
        p("increase brightness", "BRIGHTNESS|null|null|-2|-1");
        p("make the screen darker", "BRIGHTNESS|null|null|-1|-1");
        p("full brightness", "BRIGHTNESS|null|null|100|-1");
        p("set volume to 40 percent", "VOLUME_SET|null|null|40|-1");
        p("turn on do not disturb", "DND|null|null|1|-1");
        p("turn off DND", "DND|null|null|0|-1");
        p("silent mode", "RINGER|null|null|0|-1");
        p("put the phone on vibrate", "RINGER|null|null|1|-1");
        p("open battery settings", "SETTINGS_PAGE|battery|null|-1|-1");
        p("turn on hotspot", "SETTINGS_PAGE|hotspot|null|-1|-1");
        p("turn on mobile data", "SETTINGS_PAGE|mobile data|null|-1|-1");
        p("show my photos", "OPEN_APP|gallery|null|-1|-1");
        p("add meeting with Ravi tomorrow at 5 pm", "CALENDAR|ravi|null|1020|1");
        p("schedule an appointment dentist at 10 am", "CALENDAR|dentist|null|600|0");
        all("read my notifications", "[NOTIFICATIONS|null|null|-1|-1, READ_SCREEN|null|null|-1|-1]");
        p("turn on wifi", "WIFI|null|null|-1|-1");
        p("volume up", "VOLUME_UP|null|null|-1|-1");
        // writing and PDFs
        p("check for updates", "UPDATE|null|null|-1|-1");
        p("update yourself", "UPDATE|null|null|-1|-1");
        p("is there a new version", "UPDATE|null|null|-1|-1");
        p("my name is Sai Kiran", "MY_NAME|sai kiran|null|-1|-1");
        p("write a leave letter to my manager", "WRITE|my manager|leave letter|-1|-1");
        p("write a letter to the principal asking for two days leave", "WRITE|the principal asking for two days leave|letter|-1|-1");
        p("write an essay on climate change", "WRITE|climate change|essay|-1|-1");
        p("draft an application", "WRITE|null|application|-1|-1");
        p("make a pdf", "PDF|null|null|-1|-1");
        p("make a pdf of my notes", "PDF|my notes|null|-1|-1");
        p("save it as pdf", "PDF|null|null|-1|-1");
        p("convert this to pdf", "PDF|null|null|-1|-1");
        p("write an email to Ravi about tomorrow's meeting", "EMAIL|ravi|tomorrow's meeting|-1|-1");
        p("compose a mail to my manager regarding leave", "EMAIL|my manager|leave|-1|-1");
        // WhatsApp calls and call controls
        p("video call Chintu", "WHATSAPP_CALL|chintu|null|1|-1");
        p("audio call Ravi", "WHATSAPP_CALL|ravi|null|0|-1");
        p("make a voice call to Amma", "WHATSAPP_CALL|amma|null|0|-1");
        p("whatsapp audio call Chintu", "WHATSAPP_CALL|chintu|null|0|-1");
        p("call Chintu", "CALL|chintu|null|-1|-1");
        p("end call", "CALL_CONTROL|null|null|0|-1");
        p("hang up", "CALL_CONTROL|null|null|0|-1");
        p("answer the call", "CALL_CONTROL|null|null|1|-1");
        p("decline", "CALL_CONTROL|null|null|2|-1");
        p("mute the call", "CALL_CONTROL|null|null|3|-1");
        p("switch camera", "CALL_CONTROL|null|null|4|-1");
        p("turn off camera", "CALL_CONTROL|null|null|5|-1");
        p("speaker on", "CALL_CONTROL|null|null|6|-1");
        p("mute", "MUTE|null|null|-1|-1");
        // conversation
        p("call him", "CALL|him|null|-1|-1");
        p("call back", "CALL|back|null|-1|-1");
        p("talk in Telugu", "LANGUAGE|telugu|null|-1|-1");
        p("speak to me in Hindi", "LANGUAGE|hindi|null|-1|-1");
        p("speak in English", "LANGUAGE|english|null|-1|-1");
        p("answer the call on speaker", "CALL_CONTROL|null|null|1|1");
        p("pick up in speaker mode", "CALL_CONTROL|null|null|1|1");
        eq("action 1", Parser.isAction("book a cab to the airport"), true);
        eq("action 2", Parser.isAction("like the first post on Instagram"), true);
        eq("chat 1", Parser.isAction("I am bored"), false);
        eq("chat 2", Parser.isAction("how are you doing today"), false);
        p("I am bored", "ASK|I am bored|null|-1|-1");
        // messages
        p("read my messages", "READ_MESSAGES|null|null|-1|-1");
        p("read my WhatsApp messages", "READ_MESSAGES|null|whatsapp|-1|-1");
        p("read messages from Ravi", "READ_MESSAGES|ravi|null|-1|-1");
        p("any new messages", "READ_MESSAGES|null|null|-1|-1");
        p("what did Amma say", "READ_MESSAGES|amma|null|-1|-1");
        p("reply I'm on my way", "REPLY|null|I'm on my way|-1|-1");
        p("reply to Ravi saying See you at 5", "REPLY|ravi|See you at 5|-1|-1");
        p("reply", "REPLY|null|null|-1|-1");
        p("check my emails", "OPEN_APP|gmail|null|-1|-1");
        p("message Ravi saying hi", "SMS|ravi|hi|-1|-1");
        // assistant name
        p("your name is Buddy", "RENAME|buddy|null|-1|-1");
        p("call yourself Buddy", "RENAME|buddy|null|-1|-1");
        Parser.setNames("Buddy");
        p("hey Buddy open YouTube", "OPEN_APP|youtube|null|-1|-1");
        p("Buddy call Amma", "CALL|amma|null|-1|-1");
        Parser.setNames("Tony");
        p("Tony call Amma", "CALL|amma|null|-1|-1");
        // installed apps
        p("search shoes in Flipkart", "APP_SEARCH|flipkart|shoes|-1|-1");
        p("find biryani on Swiggy", "APP_SEARCH|swiggy|biryani|-1|-1");
        p("look for jeans on myntra app", "APP_SEARCH|myntra|jeans|-1|-1");
        p("install Instagram", "APP_INSTALL|instagram|null|-1|-1");
        p("download Snapchat from play store", "APP_INSTALL|snapchat|null|-1|-1");
        p("uninstall Candy Crush", "APP_UNINSTALL|candy crush|null|-1|-1");
        p("delete the Truecaller app", "APP_UNINSTALL|truecaller|null|-1|-1");
        p("WhatsApp app info", "APP_INFO|whatsapp|null|-1|-1");
        p("clear cache of Chrome", "APP_INFO|chrome|null|-1|-1");
        p("search cricket score", "SEARCH|cricket score|null|-1|-1");
        p("search Believer on YouTube", "YOUTUBE|believer|null|-1|-1");
        p("stop the music", "MEDIA|null|null|0|-1");
        // Maps routes
        p("set navigation from Saloora to Nizamabad", "ROUTE|nizamabad|from=saloora;via=;mode=|0|-1");
        p("directions from Hyderabad to Warangal via Jangaon by bike", "ROUTE|warangal|from=hyderabad;via=jangaon;mode=bike|0|-1");
        p("navigate from Bodhan to Nizamabad", "ROUTE|nizamabad|from=bodhan;via=;mode=|0|-1");
        p("add a stop at Armoor", "ROUTE|armoor|null|1|-1");
        p("add Kamareddy as a stop", "ROUTE|kamareddy|null|1|-1");
        p("remove the stop Armoor", "ROUTE|armoor|null|2|-1");
        p("change destination to Hyderabad", "ROUTE|hyderabad|null|3|-1");
        p("avoid tolls", "ROUTE|avoid tolls|null|5|-1");
        p("by bus", "ROUTE|mode bus|null|5|-1");
        p("edit stops", "ROUTE|null|null|7|-1");
        p("start navigation", "ROUTE|null|null|6|-1");
        p("navigate to Charminar", "NAVIGATE|charminar|null|0|-1");
        // alarms on / off / repeating
        p("turn off the 6 am alarm", "CLOCK|6:0|null|0|-1");
        p("delete all alarms", "CLOCK|all|null|0|-1");
        p("turn on the 6 am alarm", "CLOCK|6:0|null|3|-1");
        p("enable all alarms", "CLOCK|all|null|3|-1");
        p("turn the 7:30 alarm back on", "CLOCK|7:30|null|3|-1");
        p("set an alarm for 6 am", "ALARM|null|null|6|0");
        p("cancel my alarm", "CLOCK|null|null|0|-1");
        p("set an alarm for 6 am every day", "ALARM|1234567|null|6|0");
        p("set alarm at 7 am on weekdays", "ALARM|23456|null|7|0");
        p("set an alarm for 9 pm every monday and friday", "ALARM|26|null|21|0");
        p("set an alarm called gym at 5 am", "ALARM|null|gym|5|0");
        // phone facts
        p("what is my android version", "PHONE_INFO|android|null|-1|-1");
        p("find the Android version", "PHONE_INFO|android|null|-1|-1");
        p("how much storage is left", "PHONE_INFO|storage|null|-1|-1");
        p("which phone is this", "PHONE_INFO|model|null|-1|-1");
        p("open about phone", "SETTINGS_PAGE|about phone|null|-1|-1");
        all("open the Calculator app and work out 25 plus 17", "[OPEN_APP|calculator|null|-1|-1, CALC|25 plus 17 is 42.|null|-1|-1]");
        all("open Swiggy and order biryani", "[OPEN_APP|swiggy|null|-1|-1, ASK|order biryani|inapp:swiggy|-1|-1]");
        all("turn on the flashlight and then turn it off", "[FLASH_ON|null|null|-1|-1, FLASH_OFF|null|null|-1|-1]");
        all("turn off wifi and turn it back on", "[WIFI|null|null|-1|-1, WIFI|null|null|-1|-1]");
        // music
        all("open Spotify and play music", "[MUSIC||spotify|-1|-1]");
        all("open spotify and play arijit singh songs", "[MUSIC|arijit singh songs|spotify|-1|-1]");
        p("play Believer on Spotify", "MUSIC|believer|spotify|-1|-1");
        p("play Telugu songs on JioSaavn", "MUSIC|telugu songs|jiosaavn|-1|-1");
        p("open Spotify", "OPEN_APP|spotify|null|-1|-1");
        p("pause music", "MEDIA|null|null|0|-1");
        p("play music", "MEDIA|null|null|1|-1");
        p("resume", "MEDIA|null|null|1|-1");
        p("next song", "MEDIA|null|null|2|-1");
        p("previous song", "MEDIA|null|null|3|-1");
        // screen control
        p("tap send", "TAP|send|null|-1|-1");
        p("tab Chintu", "TAP|chintu|null|-1|-1");
        p("t a p Chintu", "TAP|chintu|null|-1|-1");
        p("Tony tab on Chintu", "TAP|chintu|null|-1|-1");
        p("select Chintu", "TAP|chintu|null|-1|-1");
        p("click on wrong mark in current page", "TAP|close|null|-1|-1");
        p("tap the cross", "TAP|close|null|-1|-1");
        p("press X", "TAP|close|null|-1|-1");
        p("click on white button for photo", "TAP|shutter|null|-1|-1");
        p("press the shutter", "TAP|shutter|null|-1|-1");
        p("tap like on this page", "TAP|like|null|-1|-1");
        all("open WhatsApp then tab Chintu", "[OPEN_APP|whatsapp|null|-1|-1, TAP|chintu|null|-1|-1]");
        all("open WhatsApp and select Chintu", "[OPEN_APP|whatsapp|null|-1|-1, TAP|chintu|null|-1|-1]");
        p("click on the Chintu chat", "TAP|chintu chat|null|-1|-1");
        p("press the like button", "TAP|like|null|-1|-1");
        p("send it", "TAP|send|null|-1|-1");
        p("scroll down", "SCROLL|down|null|-1|-1");
        p("scroll up", "SCROLL|up|null|-1|-1");
        p("go back", "BACK|null|null|-1|-1");
        p("go home", "HOME|null|null|-1|-1");
        p("recent apps", "RECENTS|null|null|-1|-1");
        p("open notifications", "NOTIFICATIONS|null|null|-1|-1");
        p("take a screenshot", "SCREENSHOT|null|null|-1|-1");
        p("lock the phone", "LOCK|null|null|-1|-1");
        p("read the screen", "READ_SCREEN|null|null|-1|-1");
        p("type Hello How are you", "TYPE|Hello How are you|null|-1|-1");
        all("open WhatsApp and tap Chintu", "[OPEN_APP|whatsapp|null|-1|-1, TAP|chintu|null|-1|-1]");
        all("open YouTube and scroll down", "[OPEN_APP|youtube|null|-1|-1, SCROLL|down|null|-1|-1]");
        all("open Instagram then scroll down and tap like", "[OPEN_APP|instagram|null|-1|-1, SCROLL|down|null|-1|-1, TAP|like|null|-1|-1]");
        p("check my emails","OPEN_APP|gmail|null|-1|-1");
        p("show me my inbox", "OPEN_APP|gmail|null|-1|-1");
        // handled on the phone by Actions.appFromSentence (opens the named installed app)
        p("just see my inbox in Gmail", "ASK|just see my inbox in Gmail|null|-1|-1");
        p("open WhatsApp","OPEN_APP|whatsapp|null|-1|-1");
        p("turn on the flashlight", "FLASH_ON|null|null|-1|-1");
        p("torch off", "FLASH_OFF|null|null|-1|-1");
        p("volume up", "VOLUME_UP|null|null|-1|-1");
        p("decrease the volume", "VOLUME_DOWN|null|null|-1|-1");
        p("mute", "MUTE|null|null|-1|-1");
        p("set an alarm for 6:30 a.m.", "ALARM|null|null|6|30");
        p("wake me up at 7 pm", "ALARM|null|null|19|0");
        p("set alarm for seven thirty in the morning", "ALARM|null|null|7|30");
        p("set alarm at 12 am", "ALARM|null|null|0|0");
        p("open alarm", "ALARM|null|null|-1|-1");
        p("set a timer for 5 minutes", "TIMER|null|null|300|-1");
        p("timer for one hour and thirty minutes", "TIMER|null|null|5400|-1");
        p("set timer for half an hour", "TIMER|null|null|1800|-1");
        p("set a timer for a minute", "TIMER|null|null|60|-1");
        p("remind me in 10 minutes", "TIMER|null|null|600|-1");
        p("turn on wi-fi", "WIFI|null|null|-1|-1");
        p("open bluetooth", "BLUETOOTH|null|null|-1|-1");
        p("how much battery is left", "BATTERY|null|null|-1|-1");
        p("what's the time", "TIME|null|null|-1|-1");
        p("what time is it", "TIME|null|null|-1|-1");
        p("what is today's date", "DATE|null|null|-1|-1");
        p("what day is it", "DATE|null|null|-1|-1");
        p("tell me a joke", "JOKE|null|null|-1|-1");
        p("hello", "HELLO|null|null|-1|-1");
        p("who are you", "WHO|null|null|-1|-1");
        p("what can you do", "HELP|null|null|-1|-1");
        p("thank you Tony", "THANKS|null|null|-1|-1");
        p("play Arijit Singh songs on YouTube", "YOUTUBE|arijit singh songs|null|-1|-1");
        p("play believer", "YOUTUBE|believer|null|-1|-1");
        p("search for cricket score", "SEARCH|cricket score|null|-1|-1");
        p("google best phones 2026", "SEARCH|best phones 2026|null|-1|-1");
        p("Who is the Prime Minister of India?", "ASK|Who is the Prime Minister of India?|null|-1|-1");
        p("Tony what is photosynthesis", "ASK|what is photosynthesis|null|-1|-1");

        List<String> apps = Arrays.asList("YouTube", "YouTube Music", "Camera", "Google", "Maps", "WhatsApp", "Settings", "Mi Video");
        eq("youtube", apps.get(Match.best("youtube", apps, 55)), "YouTube");
        eq("you tube", apps.get(Match.best("you tube", apps, 55)), "YouTube");
        eq("whats app", apps.get(Match.best("whats app", apps, 55)), "WhatsApp");
        eq("camera", apps.get(Match.best("camera", apps, 55)), "Camera");
        eq("google maps", apps.get(Match.best("google maps", apps, 55)), "Maps");
        eq("setting", apps.get(Match.best("setting", apps, 55)), "Settings");
        eq("unknown app", Match.best("instagram", apps, 55), -1);
        List<String> people = Arrays.asList("Amma", "Ravi Kumar", "Ravi Teja", "Priya");
        eq("ravi kumar", people.get(Match.best("ravi kumar", people, 70)), "Ravi Kumar");
        eq("amma", people.get(Match.best("amma", people, 70)), "Amma");
        eq("priya", people.get(Match.best("pria", people, 55)), "Priya");

        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
