package net.craftproxy.mod.legacy.openal;

import java.util.ArrayList;
import java.util.List;

public final class ALUtil {
    private ALUtil() {
    }

    public static List<String> getStringList(long device, int name) {
        String all = ALC10.alcGetString(device, name);
        List<String> list = new ArrayList<>();
        if (all != null) for (String entry : all.split("\0")) if (!entry.isEmpty()) list.add(entry);
        return list;
    }
}
