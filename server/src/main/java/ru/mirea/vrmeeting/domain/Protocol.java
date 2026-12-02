package ru.mirea.vrmeeting.domain;

import java.time.LocalTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Протокол совещания (сущность «Протокол»). Состав протокола задаёт ProtocolBuilder,
 * а правило утверждения принадлежит самому протоколу.
 */
public class Protocol {

    public enum Status { DRAFT, APPROVED }

    public enum ApprovalResult { OK, NOT_ORGANIZER, ALREADY_APPROVED, HAS_ERRORS }

    private final List<AttendanceRecord> attendance;
    private final Map<AgendaItem, List<Decision>> decisionsByItem;
    private final List<Issue> issues;
    private Status status = Status.DRAFT;
    private Participation approvedBy;
    private LocalTime approvedAt;

    public Protocol(List<AttendanceRecord> attendance, LinkedHashMap<AgendaItem, List<Decision>> decisionsByItem,
                    List<Issue> issues) {
        this.attendance = List.copyOf(attendance);
        this.decisionsByItem = Collections.unmodifiableMap(decisionsByItem);
        this.issues = List.copyOf(issues);
    }

    public ApprovalResult approve(Participation who, LocalTime time) {
        if (!who.role().canApproveProtocol()) {
            return ApprovalResult.NOT_ORGANIZER;
        }
        if (status == Status.APPROVED) {
            return ApprovalResult.ALREADY_APPROVED;
        }
        if (errorCount() > 0) {
            return ApprovalResult.HAS_ERRORS;
        }
        status = Status.APPROVED;
        approvedBy = who;
        approvedAt = time;
        return ApprovalResult.OK;
    }

    public long errorCount() {
        return issues.stream().filter(Issue::isError).count();
    }

    public long warningCount() {
        return issues.size() - errorCount();
    }

    public List<AttendanceRecord> attendance() { return attendance; }
    /** Пункты повестки в порядке рассмотрения и решения по каждому из них. */
    public Map<AgendaItem, List<Decision>> decisionsByItem() { return decisionsByItem; }
    public List<Issue> issues() { return issues; }
    public Status status() { return status; }
    public Participation approvedBy() { return approvedBy; }
    public LocalTime approvedAt() { return approvedAt; }
}
