const { expect } = require('chai');
const fs = require('node:fs');
const path = require('node:path');

const definitions = path.resolve(__dirname, '../../generalapplication');
const caseFields = require(path.join(definitions, 'CaseField/CaseFieldGAspec.json'));
const eventFields = require(path.join(definitions, 'CaseEventToFields/ApplicationResponseGAspec.json'));
const authorizationFiles = [
  'AuthorisationCaseField/AuthorisationCaseFieldGAspec.json',
  'AuthorisationCaseField/AuthorisationCaseFieldGAspec-CUI.json',
  'AuthorisationCaseField/AuthorisationCaseFieldGAspec-CUI-Welsh.json'
];

const labels = {
  generalAppRespondent1RepresentativeLabel1v2SS: 'Have both defendants agreed to the order the applicant asked the court to make?',
  generalAppRespondent1RepresentativeLabel1v2SSVaryJudgement: 'Do both defendants agree the court should make the order that the applicant has requested?',
  generalAppRespondent1RepresentativeLabelDefault: 'Do you agree that the court should make the order that the applicant has requested?',
  gaRespondentConsentLabel1v2SS: 'Have both defendants agreed to the order the applicant asked the court to make?',
  gaRespondentConsentLabel1v2SSVaryJudgement: 'Do both defendants agree the court should make the order that the applicant has requested?',
  gaRespondentConsentLabelDefault: 'The applicant has confirmed that you have agreed to the order that the applicant has requested the court to make. Is this correct?'
};

function getField(id) {
  return caseFields.find(field => field.ID === id);
}

function getEventField(id) {
  return eventFields.find(field => field.CaseFieldID === id);
}

describe('1V2 same solicitor GA response wording', () => {
  it('defines the same-solicitor flag on GENERALAPPLICATION cases', () => {
    expect(getField('useSameSolicitorResponseWording')).to.include({
      CaseTypeID: 'GENERALAPPLICATION',
      Label: ' ',
      FieldType: 'YesOrNo',
      SecurityClassification: 'Public'
    });
    expect(getEventField('useSameSolicitorResponseWording')).to.include({
      DisplayContext: 'MANDATORY',
      PageID: 'GARespondent1RespScreen',
      PageDisplayOrder: 4,
      PageFieldDisplayOrder: 1,
      FieldShowCondition: 'generalAppVaryJudgementType = "DO_NOT_SHOW_IN_UI"'
    });
    expect(getField('varyPaymentTermsResponseWording')).to.include({
      CaseTypeID: 'GENERALAPPLICATION',
      Label: ' ',
      FieldType: 'YesOrNo',
      SecurityClassification: 'Public'
    });
    expect(getEventField('varyPaymentTermsResponseWording')).to.include({
      DisplayContext: 'MANDATORY',
      PageID: 'GARespondent1RespScreen',
      PageDisplayOrder: 4,
      PageFieldDisplayOrder: 2,
      FieldShowCondition: 'generalAppVaryJudgementType = "DO_NOT_SHOW_IN_UI"'
    });
    expect(getField('respondent2SameLegalRepresentative')).to.equal(undefined);
    expect(getEventField('generalAppVaryJudgementType')).to.have.property('PageShowCondition', 'generalAppVaryJudgementType = "DO_NOT_SHOW_IN_UI"');
  });

  it('uses the approved wording for the standard and Vary Payment Terms journeys', () => {
    Object.entries(labels).forEach(([id, label]) => {
      expect(getField(id), `${id} definition`).to.include({
        CaseTypeID: 'GENERALAPPLICATION',
        Label: label,
        FieldType: 'Label',
        SecurityClassification: 'Public'
      });
    });
  });

  it('replaces the original prompts on the respondent consent page without changing other journeys', () => {
    expect(getField('gaRespondentConsent').Label).to.equal(' ');

    const expected = [
      ['gaRespondentConsentLabel1v2SS', 'useSameSolicitorResponseWording = "Yes" AND varyPaymentTermsResponseWording = "No"', 'Y'],
      ['gaRespondentConsentLabel1v2SSVaryJudgement', 'useSameSolicitorResponseWording = "Yes" AND varyPaymentTermsResponseWording = "Yes"', 'Y'],
      ['gaRespondentConsentLabelDefault', 'useSameSolicitorResponseWording != "Yes"', 'Y']
    ];

    expected.forEach(([id, condition, summaryOption]) => {
      expect(getEventField(id)).to.include({
        DisplayContext: 'READONLY',
        PageID: 'GARespondentConsent',
        PageDisplayOrder: 3,
        PageFieldDisplayOrder: 1,
        FieldShowCondition: condition,
        ShowSummaryChangeOption: summaryOption
      });
    });
    expect(getEventField('gaRespondentConsent').PageFieldDisplayOrder).to.equal(2);
  });

  it('uses the standard prompt on the representative response page only for same solicitors', () => {
    expect(getField('generalAppRespondent1Representative').Label).to.equal(' ');

    const expected = [
      ['generalAppRespondent1RepresentativeLabel1v2SS', 'useSameSolicitorResponseWording = "Yes" AND varyPaymentTermsResponseWording = "No"', 'Y'],
      ['generalAppRespondent1RepresentativeLabel1v2SSVaryJudgement', 'useSameSolicitorResponseWording = "Yes" AND varyPaymentTermsResponseWording = "Yes"', 'Y'],
      ['generalAppRespondent1RepresentativeLabelDefault', 'useSameSolicitorResponseWording != "Yes"', 'Y']
    ];

    expected.forEach(([id, condition, summaryOption]) => {
      expect(getEventField(id)).to.include({
        DisplayContext: 'READONLY',
        PageID: 'GARespondent1RespScreen',
        PageDisplayOrder: 4,
        PageFieldDisplayOrder: 3,
        FieldShowCondition: condition,
        ShowSummaryChangeOption: summaryOption
      });
    });
    expect(getEventField('useSameSolicitorResponseWording').PageFieldDisplayOrder).to.be.lessThan(
      getEventField('generalAppRespondent1RepresentativeLabel1v2SS').PageFieldDisplayOrder
    );
    expect(getEventField('varyPaymentTermsResponseWording').PageFieldDisplayOrder).to.be.lessThan(
      getEventField('generalAppRespondent1RepresentativeLabel1v2SS').PageFieldDisplayOrder
    );
    expect(getEventField('generalAppRespondent1Representative').PageFieldDisplayOrder).to.equal(4);
  });

  it('retains consent reason, upload guidance, and evidence fields after adding the prompt', () => {
    [
      ['generalAppRespondConsentReason', 3],
      ['generalAppRespondConsentUploadLabel', 4],
      ['generalAppRespondConsentDocument', 5],
      ['generalAppRespondReason', 5],
      ['generalAppRespondUploadLabel', 6],
      ['generalAppRespondDocument', 7]
    ].forEach(([id, order]) => {
      expect(getEventField(id), id).to.have.property('PageFieldDisplayOrder', order);
    });
  });

  it('authorizes each conditional prompt for every GA definition variant', () => {
    const ids = [...Object.keys(labels), 'useSameSolicitorResponseWording', 'varyPaymentTermsResponseWording'];
    authorizationFiles.forEach(relativePath => {
      const authorization = JSON.parse(fs.readFileSync(path.join(definitions, relativePath), 'utf8'));
      ids.forEach(id => {
        expect(authorization.some(entry => entry.CaseFieldID === id), `${relativePath}: ${id}`).to.equal(true);
      });
    });
  });

  it('allows CUI respondents to create and update the response wording flags', () => {
    const authorization = JSON.parse(fs.readFileSync(
      path.join(definitions, 'AuthorisationCaseField/AuthorisationCaseFieldGAspec-CUI.json'),
      'utf8'
    ));

    ['useSameSolicitorResponseWording', 'varyPaymentTermsResponseWording'].forEach(id => {
      const entry = authorization.find(field => field.CaseFieldID === id);
      expect(entry, id).to.include({
        CaseTypeID: 'GENERALAPPLICATION',
        CRUD: 'CRU'
      });
      expect(entry.UserRoles).to.have.members(['citizen-profile', 'cui-admin-profile']);
    });
  });
});
