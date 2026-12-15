Feature: Multiparty PoC: the service's own access control

  # Written for the PoC's demo video from the acceptance criteria of CFTD-115. The policy is described in
  # ../../access-control.md.

  @jira:CFTD-115
  Rule: One policy, read from the service's own tables, decides what each user sees and may do

    AS A service team
    I WANT one policy, read from the service's own tables of parties, claims and representation, to decide what each user sees and may do
    SO THAT access works for any number of parties and claims without a CCD case role per party slot

    Background:
      Given the seeded cases of the multiparty PoC on the local stack
      And CCD case roles only admit each firm to the case

    Scenario: AC01 A representative acting across several claims sees each claim at its own level of detail
      Given Brennan LLP acts for the builder on claims 2, 3 and 4 of case 1800-0000-0000-0034, and is not a party to claim 1
      When Brennan LLP reads the service's case overview
      Then claim 1 shows "You are not a party to this claim, so you can see who is on it but not their responses."

    Scenario: AC02 Two representatives opening the same case see different content
      Given Aldgate Legal has opened case 1800-0000-0000-0026
      When Bramley & Co opens the same case in Manage Case
      Then the "Parties and claims" tab shows "You act for" with Bramley & Co's own five clients

    Scenario: AC03 A representative can respond only for their own clients
      When Bramley & Co chooses "Respond for parties"
      Then the screen lists only their own clients, from "Driver 15" to "Driver 19"

    Scenario: AC04 A submission for a party the user does not represent is refused
      When a request from Bramley & Co names Driver 09, one of Aldgate Legal's clients
      Then data-store passes it to the service's handler, which refuses it
      And the screen shows "You do not act for Driver 09 on claim 1"
