Feature: Multiparty PoC: a legal representative in Manage Case

  # Written for the PoC's demo video from the acceptance criteria of CFTD-112. The PoC's seeded cases are described
  # in ../../data-model.md; the screens in ../../screens.md.

  @jira:CFTD-112
  Rule: A legal representative works on a case with many parties and several claims

    AS A legal representative acting for some of the parties on a multiparty case
    I WANT to see where each party stands on each claim, and to respond for several of my clients at once
    SO THAT a case can hold any number of parties and claims without the screens becoming unusable

    Background:
      Given the local cftlib stack is running with ExUI and civil-service's decentralised runtime
      And case 1800-0000-0000-0026 is a motorway pile-up: Morgan Hale v 22 drivers on claim 1, and a contribution claim between three of them
      And Aldgate Legal acts for 14 of the drivers, Bramley & Co for 5, and Cartwright Solicitors for Morgan Hale

    Scenario: AC01 The case opens in Manage Case, built for the signed-in representative
      When Aldgate Legal signs in to Manage Case and opens the case
      Then the case shows the "Parties and claims" tab, built by the service for the signed-in user

    Scenario: AC02 A case with many parties stays readable
      When the representative reads the "Parties and claims" tab
      Then it shows one table per claim, starting with "Claim 1 (claim)", and a row for each party
      And it shows "You act for" with the representative's own clients

    Scenario: AC03 Parties on the same claim can be at different steps
      When the representative reads claim 1
      Then the "Step" column shows defendants at "Claimant to decide", "Proceeding" and "Response due" on the same claim

    Scenario: AC04 A case can hold several claims, and shows how they relate
      Given case 1800-0000-0000-0034: a homeowner sues an architect, who brings in the builder, who brings in the brick supplier, who counterclaims
      When Brennan LLP, acting for the builder, opens the service's case overview
      Then it shows "Claims on this case", with "Additional claim brought in claim 1" and "Counterclaim brought in claim 3"

    Scenario: AC05 A representative is offered only their own clients
      When the representative chooses "Respond for parties" in Manage Case
      Then ExUI sends them to the service's screen "Respond for your clients"
      And it lists only their clients whose response is due, from "Driver 06" to "Driver 14"

    Scenario: AC06 A representative responds for a chosen subset of their clients in one submission
      When they include Driver 06 with a full defence and Driver 07 with a part admission of £750, and file the responses
      Then the screen says "Tick each client this submission is for, and choose their response. Clients can give different responses."

    Scenario: AC07 Only the clients in the submission move on
      Then the service's case overview shows "Responses filed"
      And the rows for "Driver 06" and "Driver 07" show they now wait for the claimant to decide, while "Driver 08" still has a response due

    Scenario: AC08 CCD records the event in the case history
      When the representative goes back to the case in Manage Case
      Then the "History" tab shows the "Respond for parties" event
