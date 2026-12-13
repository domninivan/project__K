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
    @Column(name = "manager_id")
    private Long managerId;

    // Read from the owner in the same SQL query; never stored as a copy in the order.
    @org.hibernate.annotations.Formula("(select manager.full_name from app_user manager where manager.id = manager_id)")
    private String managerName;

    public String getManagerName() { return managerName; }
    public void setManagerName(String managerName) { this.managerName = managerName; }

    public Long getManagerId() { return managerId; }
    public void setManagerId(Long managerId) { this.managerId = managerId; }

    @Column(name="customer_name", length=200)
    private String customerName;
    @Column(name="contact_person", length=200)
    private String contactPerson;
    @Column(name="customer_phone", length=50)
    private String customerPhone;
    @Column(name="customer_email", length=254)
    private String customerEmail;

    public ru.mirea.production.order.dto.CustomerDTO getCustomer() {
        return customerName == null ? null : new ru.mirea.production.order.dto.CustomerDTO(
                customerName, contactPerson, customerPhone, customerEmail);
    }
    public void setCustomer(ru.mirea.production.order.dto.CustomerDTO value) {
        customerName=value.customerName(); contactPerson=value.contactPerson();
        customerPhone=value.phone(); customerEmail=value.email();
    }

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


    @Column(name="invalidation_reason",length=100) private String invalidationReason;
    @Column(name="invalidated_at") private OffsetDateTime invalidatedAt;
    @Column(name="previous_planned_finish_at") private OffsetDateTime previousPlannedFinishAt;
    @Column(name="recalculation_command_id",length=36) private String recalculationCommandId;
    @Column(name="recalculation_previous_plan_id") private Integer recalculationPreviousPlanId;
    @Column(name="recalculation_request",columnDefinition="text") private String recalculationRequest;
    public String getInvalidationReason() { return invalidationReason; }
    public OffsetDateTime getInvalidatedAt() { return invalidatedAt; }
    public OffsetDateTime getPreviousPlannedFinishAt() { return previousPlannedFinishAt; }
    public String getRecalculationCommandId() { return recalculationCommandId; }
    public Integer getRecalculationPreviousPlanId() { return recalculationPreviousPlanId; }
    public String getRecalculationRequest() { return recalculationRequest; }
    public void rememberRecalculation(String id,Integer previous,String request) {
        recalculationCommandId=id;recalculationPreviousPlanId=previous;recalculationRequest=request;
    }
    public void clearAgreement() {
        proposalPlanId=null;proposedDate=null;proposalStatus=DateProposalStatus.NONE;
        proposalComment=null;clientResponse=null;proposedAt=null;respondedAt=null;agreedDate=null;
    }
    public void invalidatePlan(String reason,OffsetDateTime at) {
        if(planStatus!=PlanStatus.INVALIDATED) {
            previousPlannedFinishAt=plannedFinishAt;invalidationReason=reason;invalidatedAt=at;
            clearAgreement();
            if(status==StatusEnum.PLANNED || status==StatusEnum.PLAN_PROPOSED) status=StatusEnum.READY_FOR_PLANNING;
        } else if(invalidatedAt==null && at!=null) {
            invalidationReason=reason;invalidatedAt=at;
        }
        planStatus=PlanStatus.INVALIDATED;
        if(calculationState==CalculationState.LINKED) calculationState=CalculationState.NOT_CALCULATED;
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
