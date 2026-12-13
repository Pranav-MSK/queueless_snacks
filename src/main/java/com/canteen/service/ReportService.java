package com.canteen.service;

import com.canteen.dao.OrderDao;
import com.canteen.dto.SalesReportResponse;
import com.canteen.util.ApiException;
import org.springframework.stereotype.Service;

import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the admin sales report. Orders count on their pickup day, the
 * slot_date of their slot, and every day in the range shows a row.
 */
@Service
public class ReportService {

    /** One year of days at most, so one report cannot scan the whole table. */
    private static final long MAX_RANGE_DAYS = 365;

    private final OrderDao orderDao;
    private final Clock clock;

    public ReportService(OrderDao orderDao, Clock clock) {
        this.orderDao = orderDao;
        this.clock = clock;
    }

    /**
     * Report for the pickup days from..to. A missing date means the other date,
     * and both missing means today, like the staff queue date.
     */
    public SalesReportResponse salesReport(String fromParam, String toParam) throws SQLException {
        LocalDate from = parseDate(fromParam, "from");
        LocalDate to = parseDate(toParam, "to");
        if (from == null && to == null) {
            from = to = LocalDate.now(clock);
        } else if (from == null) {
            from = to;
        } else if (to == null) {
            to = from;
        }
        if (from.isAfter(to)) {
            throw ApiException.badRequest("from must be on or before to");
        }
        if (ChronoUnit.DAYS.between(from, to) > MAX_RANGE_DAYS) {
            throw ApiException.badRequest("Report date range can be at most 366 days");
        }

        Map<LocalDate, SalesReportResponse.Totals> byDate = new LinkedHashMap<>();
        for (SalesReportResponse.DayRow row : orderDao.findReportByDay(from, to)) {
            byDate.put(row.date(), row.totals());
        }
        List<SalesReportResponse.DayRow> byDay = new ArrayList<>();
        SalesReportResponse.Totals totals = SalesReportResponse.Totals.zero();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            SalesReportResponse.Totals dayTotals = byDate.getOrDefault(day, SalesReportResponse.Totals.zero());
            byDay.add(new SalesReportResponse.DayRow(day, dayTotals));
            totals = totals.plus(dayTotals);
        }
        return new SalesReportResponse(from, to, totals, byDay, orderDao.findReportBySlot(from, to));
    }

    private LocalDate parseDate(String value, String name) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException ex) {
            throw ApiException.badRequest(name + " must be YYYY-MM-DD");
        }
    }
}
