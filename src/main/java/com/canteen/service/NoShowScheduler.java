package com.canteen.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.SQLException;

/**
 * Closes missed pickups on a timer, so an open order does not stay open forever.
 * A pass takes the open orders whose pickup slot ended at least two minutes ago
 * and sets them NO_SHOW with a history row and no staff user.
 */
@Component
public class NoShowScheduler {

    private static final Logger log = LoggerFactory.getLogger(NoShowScheduler.class);

    private final OrderService orderService;

    public NoShowScheduler(OrderService orderService) {
        this.orderService = orderService;
    }

    @Scheduled(initialDelayString = "${canteen.no-show.initial-delay-ms:10000}",
            fixedDelayString = "${canteen.no-show.interval-ms:15000}")
    public void closeMissedPickups() {
        try {
            int closed = orderService.closeMissedPickups();
            if (closed > 0) {
                log.info("Closed {} missed pickup(s) as NO_SHOW", closed);
            }
        } catch (SQLException ex) {
            log.warn("Could not close missed pickups: {}", ex.getMessage());
        }
    }
}
