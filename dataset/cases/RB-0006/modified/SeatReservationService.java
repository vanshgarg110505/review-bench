package com.acme.tickets;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class SeatReservationService {
    private final Map<String, Integer> remaining = new ConcurrentHashMap<>();

    public void open(String eventId, int seats) {
        remaining.put(eventId, seats);
    }

    public boolean reserve(String eventId, int seats) {
        int available = remaining.getOrDefault(eventId, 0);
        if (available < seats) {
            return false;
        }
        remaining.put(eventId, available - seats);
        return true;
    }
}
