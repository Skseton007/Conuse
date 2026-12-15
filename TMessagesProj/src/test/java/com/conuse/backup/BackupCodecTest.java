/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.conuse.backup.core.BackupCodec;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

public class BackupCodecTest {

    @Test
    public void secretsAndSessionsAreNeverIncluded() {
        assertFalse(BackupCodec.isIncluded("conuse_ai_secrets"));
        assertFalse(BackupCodec.isIncluded("conuse_ai_keys"));
        assertFalse(BackupCodec.isIncluded("conuse_ai_memory"));
        assertFalse(BackupCodec.isIncluded("userconfing"));
        assertFalse(BackupCodec.isIncluded("saved_tokens"));
        assertFalse(BackupCodec.isIncluded("anything_else"));
        assertTrue(BackupCodec.isIncluded("conuse_ai"));
        assertTrue(BackupCodec.isIncluded("conuse_templates"));
        assertTrue(BackupCodec.isIncluded("conuse_schedules"));
        for (String name : BackupCodec.INCLUDED) {
            assertFalse(name, BackupCodec.NEVER.contains(name));
        }
    }

    @Test
    public void typedRoundTrip() throws JSONException {
        Map<String, Object> in = new HashMap<>();
        in.put("instructions", "Reply in Hinglish");
        in.put("master", true);
        in.put("resume_after_min", 60);
        in.put("last", 1234567890123L);
        in.put("ratio", 0.5f);
        in.put("blocked", new HashSet<>(Arrays.asList("0:1", "0:2")));
        Map<String, Object> out = BackupCodec.decodePrefs(new JSONObject(BackupCodec.encodePrefs(in).toString()));
        assertEquals(in, out);
    }

    @Test
    public void keyLikeEntriesAreDropped() throws JSONException {
        Map<String, Object> in = new HashMap<>();
        in.put("groq_api_key", "gsk_live");
        in.put("bot_token", "123:abc");
        in.put("passcode", "1111");
        in.put("consent_pending_0:42", "my card is 4111 1111 1111 1111");
        in.put("consent_0:42", "yes:1");
        in.put("instructions", "hi");
        JSONObject enc = BackupCodec.encodePrefs(in);
        assertEquals(2, enc.length());
        assertTrue(enc.has("instructions"));
        assertTrue(enc.has("consent_0:42"));
        assertFalse(enc.toString().contains("4111"));
        assertFalse(enc.toString().contains("gsk_live"));
    }

    @Test
    public void providerNamesOnly() throws JSONException {
        String list = "[{\"id\":1,\"label\":\"Main\",\"type\":\"GROQ\",\"model\":\"m\",\"baseUrl\":\"https://x\",\"state\":\"WORKING\",\"stateText\":\"OK\"}]";
        JSONArray names = BackupCodec.providerNames(list);
        assertEquals(1, names.length());
        JSONObject p = names.getJSONObject(0);
        assertEquals(2, p.length());
        assertEquals("GROQ", p.getString("type"));
        assertEquals("Main", p.getString("label"));
        assertEquals(0, BackupCodec.providerNames("not json").length());
    }

    @Test
    public void formatCheck() throws JSONException {
        BackupCodec.check(new JSONObject().put("format", "conuse-backup").put("version", 1));
        try {
            BackupCodec.check(new JSONObject().put("format", "other"));
            fail();
        } catch (JSONException expected) {
        }
        try {
            BackupCodec.check(new JSONObject().put("format", "conuse-backup").put("version", 99));
            fail();
        } catch (JSONException expected) {
        }
    }
}
