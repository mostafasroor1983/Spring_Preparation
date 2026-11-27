package com.fintech.db.p01_domain;

import jakarta.persistence.*;

@Entity
@Table(name = "work_items")
public class WorkItem {
    public enum Status { NEW, CLAIMED, DONE }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status = Status.NEW;

    @Column(nullable = false, length = 200)
    private String payload;

    @Column(length = 50)
    private String worker;

    protected WorkItem() {}
    public WorkItem(String payload) { this.payload = payload; }

    public void claim(String worker) { this.status = Status.CLAIMED; this.worker = worker; }

    public Long getId() { return id; }
    public Status getStatus() { return status; }
    public String getPayload() { return payload; }
    public String getWorker() { return worker; }
}
