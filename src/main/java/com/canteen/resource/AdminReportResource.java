package com.canteen.resource;

import com.canteen.dto.SalesReportResponse;
import com.canteen.model.Role;
import com.canteen.service.ReportService;
import com.canteen.util.SessionAuthHelper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLException;

/**
 * ADMIN-only sales report. The method checks the session role first.
 */
@RestController
@RequestMapping("/api/admin/report")
public class AdminReportResource {

    private final ReportService reportService;
    private final SessionAuthHelper sessionAuthHelper;

    public AdminReportResource(ReportService reportService, SessionAuthHelper sessionAuthHelper) {
        this.reportService = reportService;
        this.sessionAuthHelper = sessionAuthHelper;
    }

    /** Orders, money and no-shows by pickup day and slot. from/to are YYYY-MM-DD. */
    @GetMapping
    public ResponseEntity<SalesReportResponse> report(@RequestParam(required = false) String from,
                                                      @RequestParam(required = false) String to,
                                                      HttpServletRequest httpRequest) throws SQLException {
        sessionAuthHelper.requireRole(httpRequest.getSession(false), Role.ADMIN);
        return ResponseEntity.ok(reportService.salesReport(from, to));
    }
}
