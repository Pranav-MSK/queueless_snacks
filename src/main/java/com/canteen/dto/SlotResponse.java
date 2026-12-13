package com.canteen.dto;

/**
 * Pickup slot as returned to students. Times use HH:mm. A full slot is still
 * returned, with full=true and remainingCapacity=0.
 */
public class SlotResponse {

    private int slotId;
    private String slotDate;
    private String startTime;
    private String endTime;
    private int maxCapacity;
    private int bookedCount;
    private int remainingCapacity;
    private boolean full;

    public SlotResponse() {}

    public SlotResponse(int slotId, String slotDate, String startTime, String endTime,
                        int maxCapacity, int bookedCount, int remainingCapacity, boolean full) {
        this.slotId = slotId;
        this.slotDate = slotDate;
        this.startTime = startTime;
        this.endTime = endTime;
        this.maxCapacity = maxCapacity;
        this.bookedCount = bookedCount;
        this.remainingCapacity = remainingCapacity;
        this.full = full;
    }

    public int getSlotId() { return slotId; }
    public void setSlotId(int slotId) { this.slotId = slotId; }

    public String getSlotDate() { return slotDate; }
    public void setSlotDate(String slotDate) { this.slotDate = slotDate; }

    public String getStartTime() { return startTime; }
    public void setStartTime(String startTime) { this.startTime = startTime; }

    public String getEndTime() { return endTime; }
    public void setEndTime(String endTime) { this.endTime = endTime; }

    public int getMaxCapacity() { return maxCapacity; }
    public void setMaxCapacity(int maxCapacity) { this.maxCapacity = maxCapacity; }

    public int getBookedCount() { return bookedCount; }
    public void setBookedCount(int bookedCount) { this.bookedCount = bookedCount; }

    public int getRemainingCapacity() { return remainingCapacity; }
    public void setRemainingCapacity(int remainingCapacity) { this.remainingCapacity = remainingCapacity; }

    public boolean isFull() { return full; }
    public void setFull(boolean full) { this.full = full; }
}
