Feature: Solicitors act on a multiparty claim from Manage Cases
  Proof of concept for CFTD-109. Manage Cases lists one step, "Act on your claims", which opens a page served by
  civil-service. Each defendant has their own row with their own step, and each action is saved as a CCD event.

  @jira:CFTD-112
  Rule: A solicitor opens the service's own page from Manage Cases

    Background:
      Given a civil case with one claimant, Northern Lettings Ltd
      And two defendants, Dale Joinery Ltd and Fell Roofing Ltd, each with their own solicitor firm
      And I am signed in to Manage Cases as the claimant's solicitor

    Scenario: AC01 The step is offered in Manage Cases
      When I open the case in Manage Cases
      Then the Next step list offers the step named Act on your claims

    Scenario: AC02 Manage Cases hands over to the service's page
      When I choose the step and select Go
      Then I see the heading "Civil multiparty proof of concept"
      And I am not asked to sign in again
      And the page shows "You act for" beside the name of my client
      And I see a row for "Dale Joinery Ltd" and a row for "Fell Roofing Ltd"

    Scenario: AC03 An action on one defendant is saved as an event on the case
      When I select Record a settlement on the row for Dale Joinery Ltd and confirm it
      Then I see the link "Back to the case in Manage Cases"
      And the row for Dale Joinery Ltd shows "Settled"
      And the row for Fell Roofing Ltd shows "Waiting for the response"

    Scenario: AC04 The action is in the case history
      When I go back to the case in Manage Cases and open the History tab
      Then the history shows the event "Act on your claims"
      And the event's summary shows "SETTLE"

  @jira:CFTD-115
  Rule: A solicitor sees and acts only for the parties their firm represents

    Background:
      Given a second case with the same parties
      And I am signed in to Manage Cases as the solicitor for Dale Joinery Ltd

    Scenario: AC01 The page offers the steps for my own client
      When I open the step from Manage Cases
      Then the page shows "You act for" beside the name of my client
      And the row for Dale Joinery Ltd shows the tag "Yours"
      And I see the button "Acknowledge service"
      And I see the button "Record an agreed extension"
      And I see the button "Respond to the claim"

    Scenario: AC02 The other defendant's row is a summary
      Then the row for Fell Roofing Ltd shows "Summary only"
      And there is no button to act for Fell Roofing Ltd

  @jira:CFTD-116
  Rule: Each defendant's line moves on its own

    Background:
      Given the second case, where neither defendant has responded
      And I am signed in as the solicitor for Dale Joinery Ltd

    Scenario: AC01 One defendant responds without the other
      When I select Respond to the claim on the row for Dale Joinery Ltd
      Then I see the field "Response"
      And I see the button "Confirm: Respond to the claim"

    Scenario: AC02 The two rows are at different steps and the case stays online
      When I confirm a full defence
      Then the row for Dale Joinery Ltd shows "Waiting for the claimant to decide"
      And the row for Dale Joinery Ltd shows "Defends all of the claim"
      And the row for Fell Roofing Ltd shows "Waiting for the response"

    Scenario: AC03 The response is in the case history
      When I go back to the case in Manage Cases and open the History tab
      Then the history shows the event "Act on your claims"
      And the event's summary shows "RESPOND"
