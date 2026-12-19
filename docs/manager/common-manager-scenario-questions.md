# Common Manager Interview Scenario Questions

Top scenarios to prepare — grouped by theme. Each entry lists the question and the key signals interviewers watch for.

---

## Category 1 — People Management

### Q1. Underperformer in the team
> "You have a team member who is consistently missing deadlines and producing low-quality work. How do you handle it?"

**Watch for:** Empathy + data + clear expectations + PIP if needed.

---

### Q2. Conflict between two team members
> "Two of your engineers are constantly clashing — one thinks the other's code is bad, the other feels micromanaged. How do you resolve it?"

**Watch for:** 1:1s first, then joint discussion, focus on behavior not personality.

---

### Q3. Star performer wants to leave
> "Your best engineer tells you he's got an offer from another company and is planning to leave. What do you do?"

**Watch for:** Understand *why* (money? growth? manager?), don't just counter-offer, retain via growth plan.

---

### Q4. Team member asks for promotion but isn't ready
> "A team member walks into your 1:1 and demands a promotion, but you don't think they're ready. How do you handle it?"

**Watch for:** Honest feedback + clear growth roadmap + timeline, not vague "soon."

---

### Q5. New hire is not fitting in
> "You hired an engineer 2 months ago. Skills are okay, but the team says he doesn't collaborate well. What do you do?"

**Watch for:** Early feedback, buddy system, don't wait till it's too late.

---

## Category 2 — Delivery & Release

### Q6. Mid-sprint scope change from stakeholders
> "Two weeks into a 4-week sprint, the product owner adds a critical new feature. How do you handle it?"

**Watch for:** Push back with data — show trade-offs (drop X, delay Y, or add capacity).

---

### Q7. Production incident during release
> "You just deployed to production and P1 incident is reported. How do you handle it?"

**Watch for:** Rollback first, blame-free RCA later, communicate to stakeholders.

---

### Q8. Your team missed the deadline
> "Your team missed a major release deadline. Your boss is upset. What do you say?"

**Watch for:** Own it, don't blame team, present the RCA + prevention plan.

---

### Q9. Estimate vs. Reality mismatch
> "Your team estimated 5 days but it's taken 10 and still not done. What do you do?"

**Watch for:** Understand blocker, re-plan, communicate early, learn from estimation gap.

---

## Category 3 — Stakeholder Management

### Q10. Business wants it faster, team says it's not possible
> "Business is pushing for delivery in 2 weeks. Your team says 6 weeks minimum. How do you handle it?"

**Watch for:** Negotiate — MVP first, phased release, cut scope. Don't cave, don't refuse.

---

### Q11. Disagreement with your own manager
> "Your manager wants to prioritize Feature A. You believe Feature B is more critical. How do you handle it?"

**Watch for:** Disagree with data, in private. Once decision is made, commit fully.

---

### Q12. Product Owner keeps changing priorities
> "Every sprint, the PO changes priorities mid-sprint. Team is frustrated. What do you do?"

**Watch for:** Protect the team, set boundaries via Scrum ceremonies, escalate if needed.

---

## Category 4 — Technical Leadership

### Q13. Team disagrees on architecture
> "Two senior engineers strongly disagree on the design approach. How do you break the tie?"

**Watch for:** Let them debate with data, ask questions, decide based on trade-offs, document why.

---

### Q14. Legacy system vs. rewrite
> "The codebase is legacy and painful. Team wants a full rewrite. Business wants new features. How do you balance?"

**Watch for:** Strangler pattern, incremental refactor, no big-bang rewrite.

---

### Q15. Tech debt is piling up
> "Team keeps saying tech debt is a problem, but business keeps pushing features. What do you do?"

**Watch for:** Allocate **20% capacity** to tech debt every sprint. Make it visible in metrics.

---

## Category 5 — Team Growth & Culture

### Q16. Team is demotivated
> "You notice your team's morale is low — attrition risk. What do you do?"

**Watch for:** 1:1s to understand root cause (workload, growth, recognition), act visibly.

---

### Q17. Introducing a new process (e.g., code reviews, CI/CD)
> "You want to introduce mandatory code reviews, but the team pushes back saying it slows them down. How do you handle it?"

**Watch for:** Explain "why," pilot small, measure impact, adjust based on feedback.

---

### Q18. Building a team from scratch
> "You've been asked to build a new team of 5 engineers for a greenfield project. Walk me through your approach."

**Watch for:** Hire for diversity of skills, senior first, culture-fit, ramp-up plan.

---

## Category 6 — Crisis / Difficult Situations

### Q19. You have to lay off a team member
> "HR tells you that due to budget cuts, one engineer must be let go. How do you decide and communicate?"

**Watch for:** Fair criteria (performance, role redundancy), respectful conversation, support with references.

---

### Q20. Security breach / data leak
> "A critical vulnerability was found in your service, and there's a suspected data leak. What's your first hour?"

**Watch for:** Contain first, communicate to security/leadership, RCA, prevention.

---

### Q21. Your team member made a costly mistake
> "A junior engineer accidentally deleted a production database table. What do you do?"

**Watch for:** Restore first, no blame in public, learning + prevention (permissions, backups).

---

### Q22. You disagree with a company decision
> "Leadership decides to sunset a product your team built. Team is upset. How do you handle it?"

**Watch for:** Acknowledge feelings, explain business context, redirect energy to next mission.

---

## Category 7 — Hiring & Interviews

### Q23. Candidate is strong technically but weak culturally
> "Your candidate aced the tech round but the culture-fit interviewer says he's arrogant. What do you do?"

**Watch for:** Don't compromise on culture — one bad hire poisons the team.

---

### Q24. Team is overloaded, hiring is slow
> "Team is burning out, but hiring pipeline is dry. What do you do?"

**Watch for:** Cut scope, negotiate deadlines, use contractors as short-term relief, escalate.

---

## Category 8 — Quality, Code Review & Incidents

### Q25. Junior developer introduces a production bug
> "A junior developer introduces a production bug. What do you do?"

**Watch for:** Fix first, blame the process not the person, coach in private, close the gap that let it through.

**Answer:**
1. **Contain the impact.** Check severity. If it's serious, roll back or turn off the feature flag. Otherwise, ship a hotfix. I pair the junior with a senior on the fix so they stay involved and aren't pushed aside.
2. **Communicate.** Tell stakeholders and support what's affected and when it'll be fixed. In public I say "we shipped a bug". I never say "X shipped a bug".
3. **Have a private 1:1 that's about learning, not blame.** Walk through what happened and what they'd do differently. Juniors usually feel worse than anyone, so reassure them: "Mistakes happen, what matters is how we learn."
4. **Run a blameless RCA.** The real question is *why the system let it through*. Missing test? Weak review? No staging check? A bug in production means several people and safeguards missed it.
5. **Prevent it from happening again.** Add the missing test case, tighten the review checklist, add a CI gate or a feature flag for risky changes.
6. **Rebuild confidence.** Give them the next meaningful task. Don't take responsibility away from them.

**One-liner:** *"I fix it first, protect the person, and fix the process. A junior's bug reaching production is a team gap, not an individual failure."*

---

### Q26. Reviewing code from junior team members
> "How do you review code from junior team members?"

**Watch for:** Teach, don't just correct. Explain the why, keep a balanced tone, prioritize what matters, review quickly.

**Answer:**
- **Review for correctness and design first, style last.** Let linters and formatters handle style so reviews focus on logic, edge cases, error handling, tests and security.
- **Explain the *why*.** Instead of "change this", write "this can cause an N+1 query under load. Consider a join fetch." Link to docs or examples.
- **Ask questions instead of giving orders.** "What happens if this list is empty?" makes them think it through.
- **Label severity:** `blocker` / `suggestion` / `nit`, so they know what must change and what's optional.
- **Call out what's good.** Positive reinforcement builds confidence.
- **Keep PRs small and reviews fast.** Turnaround within the same day, because waiting hurts momentum.
- **Pair on big gaps.** If a PR needs major rework, a 15-minute call beats 30 comments.
- **Track recurring themes.** If the same comment keeps coming up, turn it into a checklist item, a lint rule or a learning session.
- **Let them review too.** Juniors reviewing seniors' code learn faster.

**One-liner:** *"For juniors, code review is a mentoring tool, not a gate. I explain the why, separate blockers from nits, and turn recurring comments into standards."*

---

### Q27. The same technical issue keeps recurring
> "Your team repeatedly faces the same technical issue. How do you prevent recurrence?"

**Watch for:** Fix root causes, not symptoms. Prefer automated prevention over relying on memory. Track action items until they're closed.

**Answer:**
1. **Make the pattern visible.** Tag incidents and tickets and track how often it happens and what it costs (hours lost, customer impact). Data gets prioritization.
2. **Do a proper RCA.** Use the 5 Whys or a fishbone diagram to get past "the service crashed" to the real cause, for example "no connection pool limits plus no load testing."
3. **Fix it permanently, not with a workaround.** Assign an owner and a deadline, and put it in the sprint as a real backlog item, not as side work.
4. **Automate prevention:**
   - Tests or contract tests for that failure mode
   - CI checks, lint rules, static analysis
   - Monitoring and alerts that fire *before* users notice
   - Guardrails such as circuit breakers, rate limits and schema validation
5. **Share the knowledge.** Write a runbook, update the coding guidelines, give a short team talk.
6. **Close the loop.** Review RCA action items in the retro and watch whether the issue comes back.
7. **Justify the time.** If the fix is big, I use the frequency and cost data to get capacity from the business (this connects to tech debt, Q15).

**One-liner:** *"If it happens twice, it's a pattern. I find the root cause, automate the guardrail, assign an owner, and track it until the recurrence count is zero."*

---

### Q28. Describe a major production incident you handled
> "Describe a major production incident you handled."

**Watch for:** Calm command, a clear process (detect, mitigate, communicate, RCA), measurable outcome, lasting improvements.

**Sample answer (STAR). Replace with your real incident, numbers and stack:**

- **S:** "Right after a release on a peak business day, our order-processing service started timing out. About 30% of orders were failing and customers were affected."
- **T:** "I was the release owner and incident lead. My job was to restore service, keep stakeholders informed, and make sure it didn't happen again."
- **A:**
  1. Opened an incident bridge and assigned roles: one person on investigation, one on comms, and me coordinating.
  2. Checked dashboards and found the timeouts started exactly at deploy time, so **rolled back within ~15 minutes** instead of debugging live.
  3. Sent stakeholder updates every 30 minutes: impact, ETA, workaround.
  4. After recovery, reprocessed failed orders from the queue / DLQ so no data was lost.
  5. Ran a blameless RCA. Root cause: a new query lacked an index and exhausted the DB connection pool under real load. Staging data volume was too small to catch it.
- **R:** "Full service restored in about 20 minutes with zero data loss. Follow-up actions: production-like data in perf testing, connection pool and slow-query alerts, canary deployments, and a rollback checklist. We had no repeat of that class of issue afterwards."

**Key lessons to say out loud:** *Roll back first, debug later. Communicate early and often. Fix the system, not the person.*

---

## Top 10 Priority List (Prepare These First)

```
1.  Q1  — Underperformer                    ⭐⭐⭐
2.  Q2  — Team conflict                     ⭐⭐⭐
3.  Q3  — Star wants to leave               ⭐⭐⭐
4.  Q6  — Mid-sprint scope change           ⭐⭐⭐
5.  Q7  — Production incident               ⭐⭐⭐
6.  Q8  — Missed deadline                   ⭐⭐⭐
7.  Q10 — Business wants it faster          ⭐⭐⭐
8.  Q13 — Architecture disagreement         ⭐⭐
9.  Q15 — Tech debt vs. features            ⭐⭐
10. Q16 — Team morale low                   ⭐⭐
```

---

## Universal STAR Framework for All Scenarios

```
   S  — Situation:   Set context in 1 sentence
   T  — Task:        What was your responsibility
   A  — Action:      3–5 concrete steps YOU took
   R  — Result:      Measurable outcome + what you learned
```

---

## Related Files

- [[waters-manager-interview-prep]] — main prep doc, 60-second intro, 30 common questions
- [[scenario-team-capacity-release-owner]] — full worked example: reduced capacity + release ownership
