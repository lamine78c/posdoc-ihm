import { TestBed } from '@angular/core/testing';
import { NgbModal } from '@ng-bootstrap/ng-bootstrap';

import { GenerateFileService } from './generate-file.service';
import pdfMake from 'pdfmake/build/pdfmake';
import * as FileSaver from 'file-saver';
import * as ExcelJS from 'exceljs/dist/exceljs.min.js';
import { DateUtil } from '@app/shared/utils/DateUtil';

describe('GenerateFileService', () => {
  let service: GenerateFileService;
  let modalService: jasmine.SpyObj<NgbModal>;

  beforeEach(() => {
    const modalServiceSpy = jasmine.createSpyObj('NgbModal', ['open']);

    TestBed.configureTestingModule({
      providers: [GenerateFileService, { provide: NgbModal, useValue: modalServiceSpy }],
    });
    service = TestBed.inject(GenerateFileService);
    modalService = TestBed.inject(NgbModal) as jasmine.SpyObj<NgbModal>;
  });

  it('should be created', () => {
    expect(service).toBeTruthy();
  });

  describe('generatePDFFile', () => {
    let pdfMakeSpy: jasmine.Spy;
    let downloadSpy: jasmine.Spy;

    beforeEach(() => {
      downloadSpy = jasmine.createSpy('download');
      pdfMakeSpy = spyOn(pdfMake, 'createPdf').and.returnValue({
        download: downloadSpy,
      } as any);
    });

    it('should generate a PDF file with basic parameters', () => {
      const data = [
        ['value1', 'value2'],
        ['value3', 'value4'],
      ];
      const headers = ['Header1', 'Header2'];
      const title = 'Test PDF';

      service.generatePDFFile(data, headers, title);

      expect(pdfMakeSpy).toHaveBeenCalled();
      expect(downloadSpy).toHaveBeenCalledWith(jasmine.stringMatching(/Test_PDF_\d{8}-\d{6}\.pdf/));
    });

    it('should generate a PDF file with custom column widths', () => {
      const data = [['value1', 'value2']];
      const headers = ['Header1', 'Header2'];
      const title = 'Test PDF';
      const params = { columnWidths: [100, 200] };

      service.generatePDFFile(data, headers, title, params);

      expect(pdfMakeSpy).toHaveBeenCalled();
      expect(downloadSpy).toHaveBeenCalledWith(jasmine.stringMatching(/Test_PDF_\d{8}-\d{6}\.pdf/));
    });

    it('should generate a PDF file with custom orientation', () => {
      const data = [['value1', 'value2']];
      const headers = ['Header1', 'Header2'];
      const title = 'Test PDF';
      const params = { pageOrientation: 'landscape' };

      service.generatePDFFile(data, headers, title, params);

      expect(pdfMakeSpy).toHaveBeenCalled();
      const docDefinition = pdfMakeSpy.calls.mostRecent().args[0];
      expect(docDefinition.pageOrientation).toBe('landscape');
    });

    it('should generate a PDF file with custom total count', () => {
      const data = [['value1', 'value2']];
      const headers = ['Header1', 'Header2'];
      const title = 'Test PDF';
      const params = { nombreTotal: 100 };

      service.generatePDFFile(data, headers, title, params);

      expect(pdfMakeSpy).toHaveBeenCalled();
      expect(downloadSpy).toHaveBeenCalledWith(jasmine.stringMatching(/Test_PDF_\d{8}-\d{6}\.pdf/));
    });

    it('should format boolean data when columnDefs are provided', () => {
      const data = [['value1', true]];
      const headers = ['Header1', 'Header2'];
      const title = 'Test PDF';
      const columnDefs = [
        { field: 'field1' },
        {
          field: 'field2',
          floatingFilterComponentParams: {
            possibleLabelWithValues: [
              { value: true, label: 'Oui' },
              { value: false, label: 'Non' },
            ],
          },
        },
      ];
      const params = { columnDefs };

      service.generatePDFFile(data, headers, title, params);

      expect(pdfMakeSpy).toHaveBeenCalled();
      expect(downloadSpy).toHaveBeenCalledWith(jasmine.stringMatching(/Test_PDF_\d{8}-\d{6}\.pdf/));
    });

    it('should handle rows per page parameter', () => {
      const data = [
        ['row1', 'data1'],
        ['row2', 'data2'],
        ['row3', 'data3'],
      ];
      const headers = ['Header1', 'Header2'];
      const title = 'Test PDF';
      const params = { rowsPerPage: 2 };

      service.generatePDFFile(data, headers, title, params);

      expect(pdfMakeSpy).toHaveBeenCalled();
      expect(downloadSpy).toHaveBeenCalledWith(jasmine.stringMatching(/Test_PDF_\d{8}-\d{6}\.pdf/));
    });

    it('should handle withDetail parameter for alternating row colors', () => {
      const data = [
        ['value1', 'data1'],
        [null, 'data2'],
        ['value2', 'data3'],
      ];
      const headers = ['Header1', 'Header2'];
      const title = 'Test PDF';
      const params = { withDetail: true };

      service.generatePDFFile(data, headers, title, params);

      expect(pdfMakeSpy).toHaveBeenCalled();
      expect(downloadSpy).toHaveBeenCalledWith(jasmine.stringMatching(/Test_PDF_\d{8}-\d{6}\.pdf/));
    });
  });

  describe('generateExcelFile', () => {
    let fileSaverSpy: jasmine.Spy;

    beforeEach(() => {
      fileSaverSpy = spyOn(FileSaver, 'saveAs');
      spyOn(ExcelJS.Workbook.prototype, 'addWorksheet').and.returnValue({
        mergeCells: jasmine.createSpy('mergeCells'),
        addImage: jasmine.createSpy('addImage'),
        getCell: jasmine.createSpy('getCell').and.returnValue({
          value: '',
          font: {},
          alignment: {},
          fill: {},
        }),
        addRow: jasmine.createSpy('addRow').and.returnValue({
          eachCell: jasmine.createSpy('eachCell'),
          getCell: jasmine.createSpy('getCell').and.returnValue({
            fill: {},
          }),
        }),
        columns: [],
      } as any);
      spyOn(ExcelJS.Workbook.prototype, 'addImage').and.returnValue(0);
    });

    it('should generate an Excel file when data is within limit', () => {
      const data = [
        ['value1', 'value2'],
        ['value3', 'value4'],
      ];
      const headers = ['Header1', 'Header2'];
      const title = 'Test Excel';

      service.generateExcelFile(data, headers, title);

      expect(modalService.open).not.toHaveBeenCalled();
    });

    it('should show modal when data exceeds maximum rows', () => {
      const largeData = new Array(131000).fill(['value1', 'value2']);
      const headers = ['Header1', 'Header2'];
      const title = 'Test Excel';

      const modalRef = {
        componentInstance: {
          rowDataArray: [],
          messages: [],
          firstButton: null,
          secondButton: {},
        },
      };
      modalService.open.and.returnValue(modalRef as any);

      service.generateExcelFile(largeData, headers, title);

      expect(modalService.open).toHaveBeenCalled();
    });

    it('should generate an Excel file with custom total count', () => {
      const data = [['value1', 'value2']];
      const headers = ['Header1', 'Header2'];
      const title = 'Test Excel';
      const params = { nombreTotal: 100 };

      service.generateExcelFile(data, headers, title, params);

      expect(modalService.open).not.toHaveBeenCalled();
    });

    it('should format boolean data when columnDefs are provided', () => {
      const data = [['value1', true]];
      const headers = ['Header1', 'Header2'];
      const title = 'Test Excel';
      const columnDefs = [
        { field: 'field1' },
        {
          field: 'field2',
          floatingFilterComponentParams: {
            possibleLabelWithValues: [
              { value: true, label: 'Oui' },
              { value: false, label: 'Non' },
            ],
          },
        },
      ];
      const params = { columnDefs };

      service.generateExcelFile(data, headers, title, params);

      expect(modalService.open).not.toHaveBeenCalled();
    });

    it('should apply conditional formatting when action parameter is provided', () => {
      const data = [['value1', 'Actif']];
      const headers = ['Header1', 'Header2'];
      const title = 'Test Excel';
      const params = {
        action: 'fgColor',
        column: [{ index: 2, texte: 'Actif', color: 'FF00FF00' }],
      };

      service.generateExcelFile(data, headers, title, params);

      expect(modalService.open).not.toHaveBeenCalled();
    });

    it('should apply number format when numFmtDefs are provided', () => {
      const data = [['value1', 1234.56]];
      const headers = ['Header1', 'Header2'];
      const title = 'Test Excel';
      const params = {
        numFmtDefs: [{ number: 2, numFmt: '#,##0.00' }],
      };

      service.generateExcelFile(data, headers, title, params);

      expect(modalService.open).not.toHaveBeenCalled();
    });
  });

  describe('formatBooleanData', () => {
    it('should format boolean values based on columnDefs', () => {
      const data = [
        ['value1', true, false],
        ['value2', false, true],
      ];
      const columnDefs = [
        { field: 'field1' },
        {
          field: 'field2',
          floatingFilterComponentParams: {
            possibleLabelWithValues: [
              { value: true, label: 'Oui' },
              { value: false, label: 'Non' },
            ],
          },
        },
        {
          field: 'field3',
          floatingFilterComponentParams: {
            possibleLabelWithValues: [
              { value: true, label: 'Actif' },
              { value: false, label: 'Inactif' },
            ],
          },
        },
      ];

      service.formatBooleanData(data, columnDefs);

      expect(data[0][1]).toBe('Oui');
      expect(data[0][2]).toBe('Inactif');
      expect(data[1][1]).toBe('Non');
      expect(data[1][2]).toBe('Actif');
    });

    it('should not modify data when columnDefs have no possibleLabelWithValues', () => {
      const data = [['value1', true]];
      const columnDefs = [{ field: 'field1' }, { field: 'field2' }];

      service.formatBooleanData(data, columnDefs);

      expect(data[0][1]).toBe(true);
    });

    it('should handle empty columnDefs', () => {
      const data = [['value1', true]];
      const columnDefs = [];

      expect(() => service.formatBooleanData(data, columnDefs)).not.toThrow();
    });
  });

  describe('PDF du bilan (base64)', () => {
    // "%PDF-1.4" encodé en base64 (8 octets)
    const PDF_BASE64 = 'JVBERi0xLjQ=';
    const BLOB_URL = 'blob:http://localhost/fake-pdf';

    let saveAsSpy: jasmine.Spy;
    let windowOpenSpy: jasmine.Spy;

    const createFakeWindow = (closed = false): any => ({
      closed,
      close: jasmine.createSpy('close'),
      location: { href: '' },
      document: document.implementation.createHTMLDocument(''),
    });

    beforeEach(() => {
      saveAsSpy = spyOn(FileSaver, 'saveAs');
      windowOpenSpy = spyOn(window, 'open');
      spyOn(URL, 'createObjectURL').and.returnValue(BLOB_URL);
      spyOn(console, 'error');
    });

    describe('openPendingPdfWindow', () => {
      it("doit ouvrir un onglet vide avec un message d'attente", () => {
        const fakeWindow = createFakeWindow();
        windowOpenSpy.and.returnValue(fakeWindow);

        const result = service.openPendingPdfWindow();

        expect(windowOpenSpy).toHaveBeenCalledWith('', '_blank');
        expect(result).toBe(fakeWindow);
        expect(fakeWindow.document.title).toBe('PDF en cours de génération');
        expect(fakeWindow.document.body.textContent).toBe('Génération du PDF en cours, veuillez patienter…');
      });

      it('doit afficher le message personnalisé', () => {
        const fakeWindow = createFakeWindow();
        windowOpenSpy.and.returnValue(fakeWindow);

        service.openPendingPdfWindow('Patientez');

        expect(fakeWindow.document.body.textContent).toBe('Patientez');
      });

      it("doit retourner null si le navigateur bloque l'ouverture", () => {
        windowOpenSpy.and.returnValue(null);

        expect(service.openPendingPdfWindow()).toBeNull();
      });

      it("doit retourner l'onglet même si son document n'est pas accessible", () => {
        const fakeWindow = { closed: false, close: jasmine.createSpy('close'), location: { href: '' } } as any;
        windowOpenSpy.and.returnValue(fakeWindow);

        expect(service.openPendingPdfWindow()).toBe(fakeWindow);
      });
    });

    describe('closePendingPdfWindow', () => {
      it("doit fermer l'onglet d'attente ouvert", () => {
        const fakeWindow = createFakeWindow();

        service.closePendingPdfWindow(fakeWindow);

        expect(fakeWindow.close).toHaveBeenCalled();
      });

      it("ne doit rien faire si l'onglet est déjà fermé", () => {
        const fakeWindow = createFakeWindow(true);

        service.closePendingPdfWindow(fakeWindow);

        expect(fakeWindow.close).not.toHaveBeenCalled();
      });

      it("ne doit pas planter sans onglet", () => {
        expect(() => service.closePendingPdfWindow(null)).not.toThrow();
        expect(() => service.closePendingPdfWindow(undefined)).not.toThrow();
      });
    });

    describe('downloadPdfFromBase64', () => {
      it("doit télécharger le PDF et l'afficher dans l'onglet d'attente", () => {
        const fakeWindow = createFakeWindow();

        const result = service.downloadPdfFromBase64(PDF_BASE64, 'bilan.pdf', fakeWindow);

        expect(result).toBeTrue();
        expect(saveAsSpy).toHaveBeenCalledWith(jasmine.any(Blob), 'bilan.pdf');
        const blob: Blob = saveAsSpy.calls.mostRecent().args[0];
        expect(blob.type).toBe('application/pdf');
        expect(blob.size).toBe(8);
        expect(fakeWindow.location.href).toBe(BLOB_URL);
        expect(windowOpenSpy).not.toHaveBeenCalled();
      });

      it('doit décoder correctement le contenu du PDF en ignorant les espaces', async () => {
        service.downloadPdfFromBase64(' JVBE\nRi0x\r\nLjQ= ', 'bilan.pdf', createFakeWindow());

        const blob: Blob = saveAsSpy.calls.mostRecent().args[0];
        expect(await blob.text()).toBe('%PDF-1.4');
      });

      it('doit décoder un gros PDF réparti sur plusieurs blocs', async () => {
        // > 4 Mo de base64 pour forcer le découpage en plusieurs blocs
        const size = 3 * 1024 * 1024 + 7;
        const bytes = new Uint8Array(size);
        for (let i = 0; i < size; i++) {
          bytes[i] = i % 256;
        }
        let binary = '';
        for (let i = 0; i < size; i += 0x8000) {
          binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
        }

        service.downloadPdfFromBase64(btoa(binary), 'gros-bilan.pdf', createFakeWindow());

        const blob: Blob = saveAsSpy.calls.mostRecent().args[0];
        expect(blob.size).toBe(size);
        const decoded = new Uint8Array(await blob.arrayBuffer());
        expect(decoded[0]).toBe(0);
        expect(decoded[4 * 1024 * 1024 * 0.75]).toBe((4 * 1024 * 1024 * 0.75) % 256);
        expect(decoded[size - 1]).toBe((size - 1) % 256);
      });

      it("doit ouvrir un nouvel onglet en l'absence d'onglet d'attente", () => {
        windowOpenSpy.and.returnValue(createFakeWindow());

        const result = service.downloadPdfFromBase64(PDF_BASE64, 'bilan.pdf');

        expect(result).toBeTrue();
        expect(windowOpenSpy).toHaveBeenCalledWith(BLOB_URL, '_blank');
      });

      it("doit ouvrir un nouvel onglet si l'onglet d'attente a été fermé par l'utilisateur", () => {
        const closedWindow = createFakeWindow(true);
        windowOpenSpy.and.returnValue(createFakeWindow());

        const result = service.downloadPdfFromBase64(PDF_BASE64, 'bilan.pdf', closedWindow);

        expect(result).toBeTrue();
        expect(closedWindow.location.href).toBe('');
        expect(windowOpenSpy).toHaveBeenCalledWith(BLOB_URL, '_blank');
      });

      it("doit retourner false si l'ouverture est bloquée, tout en téléchargeant le PDF", () => {
        windowOpenSpy.and.returnValue(null);

        const result = service.downloadPdfFromBase64(PDF_BASE64, 'bilan.pdf', null);

        expect(result).toBeFalse();
        expect(saveAsSpy).toHaveBeenCalled();
      });

      it("doit utiliser le nom de fichier par défaut", () => {
        service.downloadPdfFromBase64(PDF_BASE64, undefined, createFakeWindow());

        expect(saveAsSpy).toHaveBeenCalledWith(jasmine.any(Blob), 'document.pdf');
      });

      it("doit fermer l'onglet d'attente et retourner false sans PDF", () => {
        const fakeWindow = createFakeWindow();

        const result = service.downloadPdfFromBase64('', 'bilan.pdf', fakeWindow);

        expect(result).toBeFalse();
        expect(saveAsSpy).not.toHaveBeenCalled();
        expect(fakeWindow.close).toHaveBeenCalled();
        expect(console.error).toHaveBeenCalledWith('Aucun PDF base64 fourni');
      });

      it("doit fermer l'onglet d'attente et retourner false si le base64 est invalide", () => {
        const fakeWindow = createFakeWindow();

        const result = service.downloadPdfFromBase64('@@pas-du-base64@@', 'bilan.pdf', fakeWindow);

        expect(result).toBeFalse();
        expect(saveAsSpy).not.toHaveBeenCalled();
        expect(fakeWindow.close).toHaveBeenCalled();
        expect(console.error).toHaveBeenCalledWith('Erreur lors du traitement du PDF base64:', jasmine.anything());
      });
    });
  });
});
