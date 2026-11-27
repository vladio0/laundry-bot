package com.vladio.laundry.domain;

import java.time.LocalDate;

/** A closed day ({@code hour == null}) or a single closed slot. */
public record SlotBlock(long id, LocalDate date, Integer hour, String reason) {

    public boolean wholeDay() {
        return hour == null;
    }

    public boolean covers(int slotHour) {
        return hour == null || hour == slotHour;
    }
}
