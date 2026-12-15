Feature: Multiparty PoC: a divergent defendant response

  # Written for the PoC's demo video from the acceptance criteria of CFTD-116. The before-and-after comparison is in
  # ../../divergent-journey.md.

  @jira:CFTD-116
  Rule: Defendants can respond differently, and the case stays online

    AS A legal representative on a one claimant v two defendants case
    I WANT each defendant to have their own response and their own next step
    SO THAT the case stays online when the defendants respond differently, instead of going to Caseman

    Background:
      Given case 1800-0000-0000-0125 is in today's 1v2 shape: Alex Claimant v Dana First and Eli Second
      And Defendant Firm acts for both defendants, and Claimant Firm for Alex Claimant

    Scenario: AC01 A case in today's 1v2 shape runs on the new model
      When Defendant Firm opens the case in Manage Case
      Then the "Parties and claims" tab shows "Dana First" and "Eli Second", each with their own step

    Scenario: AC02 One firm gives its two clients different responses in one sitting
      When Defendant Firm chooses "Respond for parties"
      And includes Dana First with a full defence and Eli Second with a part admission of £2,000, and files the responses
      Then the screen shows "Respond for your clients" with a response for each client

    Scenario: AC03 Each defendant moves to their own step and the case stays online
      Then the service's case overview shows "Responses filed"
      And it shows "Full defence" for one defendant and "Part admission" for the other, each at "Claimant to decide"

    Scenario: AC04 The claimant's representative decides on each defendant separately
      When Claimant Firm chooses "Decide on responses"
      Then the screen shows "Decide on each defendant separately. The claim carries on against anyone you proceed against, whatever you decide for the others."

    Scenario: AC05 Any mix of decisions is possible
      When Claimant Firm proceeds against Dana First and accepts Eli Second's admission
      Then the service's case overview shows "Decisions saved"
      And Dana First is at "Proceeding" while Eli Second's claim has ended in their admission

    Scenario: AC06 The same screens and handler serve a case with more than two defendants
      Given case 1800-0000-0000-0026 has 22 defendants
      When Cartwright Solicitors chooses "Decide on responses" and decides on several defendants differently
      Then the screen shows "Decide on the defendants' responses" with one decision per defendant who has responded

    Scenario: AC07 Each decision moves only its own defendant
      When Cartwright Solicitors saves the decisions
      Then the service's case overview shows "Decisions saved"
      And the rows for "Driver 02" and "Driver 07" show each one's own next step, and the others stay where they were
