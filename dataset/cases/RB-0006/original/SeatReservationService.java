package com.acme.tickets;

import java.util.HashMap;
import java.util.Map;

public class SeatReservationService {
    private final Map<String, Integer> remaining = new HashMap<>();

    public synchronized void open(String eventId, int seats) {
        remaining.put(eventId, seats);
    }

    public synchronized boolean reserve(String eventId, int seats) {
        int available = remaining.getOrDefault(eventId, 0);
        if (available < seats) {
            return false;
        }
        remaining.put(eventId, available - seats);
        return true;
    }
}
