package com.conuse.branding;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class BrandingTest {

    private static void same(String s) {
        assertEquals(s, Branding.apply(s));
    }

    private static void becomes(String in, String out) {
        assertEquals(out, Branding.apply(in));
    }

    @Test
    public void renamesTheApp() {
        becomes("Telegram", "Conuse");
        becomes("Welcome to Telegram.", "Welcome to Conuse.");
        becomes("Telegram for Android %1$s", "Conuse for Android %1$s");
        becomes("Please allow Telegram to send you notifications", "Please allow Conuse to send you notifications");
        becomes("Tap it to lock and unlock your Telegram app.", "Tap it to lock and unlock your Conuse app.");
        becomes("Sorry, your Telegram app is out of date. Please update Telegram.", "Sorry, your Conuse app is out of date. Please update Conuse.");
    }

    @Test
    public void keepsTelegramServiceAndProducts() {
        same("Telegram Premium");
        same("Get **Telegram Premium** for more.");
        same("Warning! All data saved in your Telegram Passport will be lost!");
        same("Telegram FAQ");
        same("Telegram Features");
        same("Run Telegram Desktop to get the QR code.");
        same("Telegram's servers");
        same("Open Telegram on your computer");
    }

    @Test
    public void keepsTheNetworkAndAccount() {
        same("Never send your login code to anyone or you can lose your Telegram account!");
        same("anyone on Telegram.");
        same("All media will stay in the Telegram cloud.");
        same("Keep a low impact background connection to Telegram for reliable notifications.");
    }

    @Test
    public void keepsOfficialAppForLoginCodes() {
        same("We've sent the code to the **Telegram** app on your other device.");
        same("We've sent the code to the **Telegram** app for %1$s on your other device.");
        same("Check your Telegram messages");
        same("The official Telegram app is available for Android, iPhone, iPad, Windows, macOS and Linux.");
    }

    @Test
    public void ignoresUrlsAndUsernames() {
        same("Visit telegram.org or @telegram");
        same("https://t.me/Telegram");
        org.junit.Assert.assertNull(Branding.apply(null));
    }
}
