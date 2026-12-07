package com.lifecheck.personal;

import android.os.SystemClock;
import com.google.android.gms.wearable.MessageClient;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class WatchLink {
    static final String REQUEST = "/lifecheck/watch/v1/request";
    private static final String STATE = "/lifecheck/watch/v1/state";

    static JSONObject request(byte[] data) throws JSONException {
        return new JSONObject(new String(data, StandardCharsets.UTF_8));
    }

    static boolean matches(RoutineRun run, JSONObject request) {
        return run != null && run.id.equals(request.optString("run"))
                && run.index == request.optInt("index", -1)
                && run.sequence == request.optInt("sequence", -1);
    }

    static void sendState(MessageClient messages, String node, JSONObject request, RoutineRun run,
            RoutineStore store) throws JSONException {
        JSONObject state = new JSONObject().put("requestTime", request.optLong("requestTime"));
        if (run != null) {
            state.put("run", run.id).put("index", run.index).put("total", run.tasks.size());
            state.put("sequence", run.sequence).put("task", run.currentTask().name);
            state.put("color", run.currentTask().color).put("paused", run.paused);
            state.put("remaining", run.timeLeft(SystemClock.elapsedRealtime()));
        } else {
            JSONArray routines = new JSONArray();
            for (RoutineStore.Routine routine : store.list()) {
                routines.put(new JSONObject().put("id", routine.id).put("name", routine.name));
            }
            state.put("routines", routines);
        }
        messages.sendMessage(node, STATE, state.toString().getBytes(StandardCharsets.UTF_8));
    }
}
