package ru.mirea.production.order.entity;
import jakarta.persistence.*;
import ru.mirea.production.order.entity.enums.PriorityEnum;
import ru.mirea.production.order.entity.enums.StatusEnum;
import ru.mirea.production.order.entity.enums.CalculationState;
import ru.mirea.production.order.entity.enums.DateProposalStatus;
import ru.mirea.production.order.entity.enums.CancellationState;
import ru.mirea.production.planning.dto.enums.PlanStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;


@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "production_order")
public class ProductionOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Integer id;

    // Nullable only for legacy orders awaiting explicit owner assignment.
    @Column(name = "client_id")
    private Long clientId;

    // Read from the owner in the same SQL query; never stored as a copy in the order.
    @org.hibernate.annotations.Formula("(select client.full_name from app_user client where client.id = client_id)")
    private String clientName;

    public String getClientName() { return clientName; }
    public void setClientName(String clientName) { this.clientName = clientName; }

    public Long getClientId() { return clientId; }
    public void setClientId(Long clientId) { this.clientId = clientId; }

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false)
    private PriorityEnum priority;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private StatusEnum status;

    @Enumerated(EnumType.STRING)
    @Column(name = "calculation_state", nullable = false)
    private CalculationState calculationState = CalculationState.NOT_CALCULATED;

    @Enumerated(EnumType.STRING)
    @Column(name = "cancellation_state", nullable = false)
    private CancellationState cancellationState = CancellationState.NONE;

    public CancellationState getCancellationState() { return cancellationState; }
    public void setCancellationState(CancellationState state) { cancellationState = state; }

    @Column(name = "go_plan_id")
    private Integer planId;

    @Enumerated(EnumType.STRING)
    @Column(name = "go_plan_status")
    private PlanStatus planStatus;

    @Column(name = "planned_finish_at")
    private OffsetDateTime plannedFinishAt;

    @Column(name = "proposal_plan_id")
    private Integer proposalPlanId;
    @Column(name = "proposed_date")
    private LocalDate proposedDate;
    @Enumerated(EnumType.STRING)
    @Column(name = "proposal_status", nullable = false)
    private DateProposalStatus proposalStatus = DateProposalStatus.NONE;
    @Column(name = "proposal_comment", length = 500)
    private String proposalComment;
    @Column(name = "client_response", length = 500)
    private String clientResponse;
    @Column(name = "proposed_at")
    private OffsetDateTime proposedAt;
    @Column(name = "responded_at")
    private OffsetDateTime respondedAt;
    @Column(name = "agreed_date")
    private LocalDate agreedDate;

    public Integer getProposalPlanId() { return proposalPlanId; }
    public LocalDate getProposedDate() { return proposedDate; }
    public DateProposalStatus getProposalStatus() { return proposalStatus; }
    public String getProposalComment() { return proposalComment; }
    public String getClientResponse() { return clientResponse; }
    public OffsetDateTime getProposedAt() { return proposedAt; }
    public OffsetDateTime getRespondedAt() { return respondedAt; }
    public LocalDate getAgreedDate() { return agreedDate; }

    public void proposeDate(Integer planId, LocalDate date, String comment, OffsetDateTime at) {
        proposalPlanId = planId;
        proposedDate = date;
        proposalComment = comment;
        proposalStatus = DateProposalStatus.PENDING;
        proposedAt = at.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        clientResponse = null;
        respondedAt = null;
    }

    public void respondToDate(boolean accepted, String comment, OffsetDateTime at) {
        proposalStatus = accepted ? DateProposalStatus.ACCEPTED : DateProposalStatus.REJECTED;
        clientResponse = comment;
        respondedAt = at.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        if (accepted) agreedDate = proposedDate;
    }

    public CalculationState getCalculationState() { return calculationState; }
    public void setCalculationState(CalculationState value) { calculationState = value; }
    public Integer getPlanId() { return planId; }
    public PlanStatus getPlanStatus() { return planStatus; }
    public OffsetDateTime getPlannedFinishAt() { return plannedFinishAt; }
    public void linkPlan(Integer id, PlanStatus state, OffsetDateTime finish) {
        planId = id;
        planStatus = state;
        plannedFinishAt = finish;
        calculationState = CalculationState.LINKED;
    }

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "comment", length = 200)
    private String comment;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ProductionOrderItem> items = new ArrayList<>();

    public ProductionOrder() {
    }

    public ProductionOrder(LocalDate dueDate, String comment) {
        this.dueDate = dueDate;
        this.comment = comment;

        this.priority = PriorityEnum.MEDIUM;
        this.status = StatusEnum.NEW;
        this.createdAt = LocalDateTime.now();
    }

    public void addItem(ProductionOrderItem item) {
        items.add(item);
        item.setOrder(this);
    }

    public Integer getId() {
        return id;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public void setDueDate(LocalDate dueDate) {
        this.dueDate = dueDate;
    }

    public PriorityEnum getPriority() {
        return priority;
    }

    public void setPriority(PriorityEnum priority) {
        this.priority = priority;
    }

    public StatusEnum getStatus() {
        return status;
    }

    public void setStatus(StatusEnum status) {
        this.status = status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public List<ProductionOrderItem> getItems() {
        return items;
    }

}
