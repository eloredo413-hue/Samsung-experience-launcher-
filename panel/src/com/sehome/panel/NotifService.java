package com.sehome.panel;

import android.app.Notification;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Supplies the panel with the current notifications. */
public class NotifService extends NotificationListenerService {
    static volatile NotifService instance;
    static volatile Runnable onChange;

    @Override public void onListenerConnected() { instance = this; changed(); }
    @Override public void onListenerDisconnected() { instance = null; changed(); }
    @Override public void onNotificationPosted(StatusBarNotification sbn) { changed(); }
    @Override public void onNotificationRemoved(StatusBarNotification sbn) { changed(); }

    private static void changed() {
        Runnable r = onChange;
        if (r != null) r.run();
    }

    /** Active notifications, newest first, without empty group summaries. */
    static List<StatusBarNotification> current() {
        NotifService s = instance;
        List<StatusBarNotification> out = new ArrayList<>();
        if (s == null) return out;
        StatusBarNotification[] all;
        try {
            all = s.getActiveNotifications();
        } catch (Exception e) {
            return out;
        }
        if (all == null) return out;
        Set<String> groupsWithChildren = new HashSet<>();
        for (StatusBarNotification n : all) {
            if ((n.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) == 0 && n.getGroupKey() != null) {
                groupsWithChildren.add(n.getGroupKey());
            }
        }
        for (StatusBarNotification n : all) {
            boolean summary = (n.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0;
            if (summary && groupsWithChildren.contains(n.getGroupKey())) continue;
            out.add(n);
        }
        StatusBarNotification[] arr = out.toArray(new StatusBarNotification[0]);
        Arrays.sort(arr, new Comparator<StatusBarNotification>() {
            @Override public int compare(StatusBarNotification a, StatusBarNotification b) {
                boolean oa = a.isOngoing(), ob = b.isOngoing();
                if (oa != ob) return oa ? -1 : 1;
                return Long.compare(b.getPostTime(), a.getPostTime());
            }
        });
        return new ArrayList<>(Arrays.asList(arr));
    }

    static void dismiss(StatusBarNotification n) {
        NotifService s = instance;
        if (s != null) {
            try { s.cancelNotification(n.getKey()); } catch (Exception ignored) { }
        }
    }

    static void dismissAll() {
        NotifService s = instance;
        if (s != null) {
            try { s.cancelAllNotifications(); } catch (Exception ignored) { }
        }
    }
}
