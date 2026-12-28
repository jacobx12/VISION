package sk.vision.assistant;

import java.util.*;

/** 8.10 D1: the offline brain must be a real routing citizen.
 *  Before the fix, MainActivity.brainPref() remapped the stored
 *  "offline" choice to "auto" and providerOn("offline") always
 *  returned false, so "Len offline" was unreachable and the
 *  offline model never joined any order. These checks pin the
 *  pure routing contract that the fixed wiring relies on:
 *  explicit offline choice, offline as Auto fallback, offline
 *  first without network, and the switch being respected. */
public class TestOfflineRouting {
    static int checks;
    static void check(boolean b) {
        if (!b) throw new AssertionError("case " + (checks + 1));
        checks++;
    }

    public static void main(String[] args) {
        String OFF = AiProviders.OFFLINE;
        // the stored preference value for the mode is the provider id
        check(Brain.BRAIN_OFFLINE.equals(OFF));
        // the offline switch defaults to on (registry default)
        check(AiProviders.defaultOn(OFF));

        Set<String> avail = new HashSet<>(Arrays.asList(
                "openrouter", "google", OFF, "openai"));
        Set<String> on = new HashSet<>(Arrays.asList(
                "openrouter", "google", OFF, "openai"));

        // explicit "Len offline": exactly the offline brain, online or not
        check(AiProviders.routeOrder("offline", avail, on, true)
                .equals(Collections.singletonList(OFF)));
        check(AiProviders.routeOrder("offline", avail, on, false)
                .equals(Collections.singletonList(OFF)));
        check(OFF.equals(AiProviders.first("offline", avail, on, true)));

        // Auto online: free cloud first, offline as the local
        // fallback before explicitly enabled paid providers
        check(AiProviders.routeOrder("auto", avail, on, true)
                .equals(Arrays.asList("openrouter", "google", OFF, "openai")));
        // Auto without network: the local model leads
        check(AiProviders.routeOrder("auto", avail, on, false).get(0)
                .equals(OFF));

        // switch off: offline joins no order, explicit choice is empty
        Set<String> onNoOff = new HashSet<>(on);
        onNoOff.remove(OFF);
        check(!AiProviders.routeOrder("auto", avail, onNoOff, true)
                .contains(OFF));
        check(AiProviders.routeOrder("offline", avail, onNoOff, true)
                .isEmpty());

        // model not downloaded (not in available): no offline anywhere
        Set<String> availNoOff = new HashSet<>(avail);
        availNoOff.remove(OFF);
        check(!AiProviders.routeOrder("auto", availNoOff, on, true)
                .contains(OFF));
        check(AiProviders.routeOrder("offline", availNoOff, on, true)
                .isEmpty());

        System.out.println("TestOfflineRouting PASS (" + checks + ")");
    }
}
