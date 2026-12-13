package com.canteen.resource;

import com.canteen.dto.SlotResponse;
import com.canteen.service.SlotService;
import com.canteen.util.SessionAuthHelper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

/**
 * Pickup slot listing. Any logged-in role may read it.
 */
@RestController
@RequestMapping("/api/slots")
public class SlotResource {

    private final SlotService slotService;
    private final SessionAuthHelper sessionAuthHelper;

    public SlotResource(SlotService slotService, SessionAuthHelper sessionAuthHelper) {
        this.slotService = slotService;
        this.sessionAuthHelper = sessionAuthHelper;
    }

    @GetMapping
    public ResponseEntity<List<SlotResponse>> listSlots(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            HttpServletRequest httpRequest) throws SQLException {
        sessionAuthHelper.requireUserId(httpRequest.getSession(false));
        return ResponseEntity.ok(slotService.listSlots(date));
    }
}
