Feature: Multiparty PoC: an unrepresented defendant

  # Written for the PoC's demo video from the acceptance criteria of CFTD-113. What the slice showed is in
  # ../../screens.md, "Citizen slice".

  @jira:CFTD-113
  Rule: An unrepresented defendant sees only where they stand, and responds

    AS AN unrepresented defendant on a claim with 21 other defendants
    I WANT to see only my own position on the claim and what I need to do next
    SO THAT I can respond without having to understand the whole case

    Background:
      Given Driver 22 has no representative and is one of 22 defendants on claim 1 of case 1800-0000-0000-0026

    Scenario: AC01 The defendant sees only their own position
      When Driver 22 signs in and opens their claim
      Then the page shows "Morgan Hale v you" and "Where you are"
      And it shows "There are 21 other defendants on this claim."

    Scenario: AC02 The pages follow the GOV.UK Design System
      When Driver 22 chooses "Respond to the claim"
      Then the page asks "How do you respond to the claim?"
      And it shows the radio options "I do not owe any of it", "I owe some of it" and "I owe all of it"

    Scenario: AC03 The same page shows the defendant's new step after they respond
      When Driver 22 says they owe £300 of the claim and submits the response
      Then the page shows "You have responded to the claim"
      And it shows "The claimant has until"

    Scenario: AC04 Responding moves only that defendant
      When Cartwright Solicitors opens the case in Manage Case
      Then the "Parties and claims" tab shows "Driver 22" waiting for the claimant to decide
      And the other defendants have not moved
