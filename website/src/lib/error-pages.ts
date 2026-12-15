export type ErrorCode = '400' | '403' | '404' | '429' | '500' | '503';

export interface ErrorPageConfig {
  code: ErrorCode;
  label: string;
  heading: string;
  description: string;
  metaTitle: string;
  metaDescription: string;
  showRetry?: boolean;
  showStatusLink?: boolean;
}

export const ERROR_PAGES: Record<ErrorCode, ErrorPageConfig> = {
  '400': {
    code: '400',
    label: 'Invalid Request',
    heading: 'Bad Request',
    description:
      'The request URL or parameters could not be processed. Check the address formatting or head back to the previous page.',
    metaTitle: '400: Bad Request | Dosezy',
    metaDescription: 'The request sent to Dosezy could not be understood due to invalid syntax or parameters.',
  },
  '403': {
    code: '403',
    label: 'Permission Denied',
    heading: 'Access Restricted',
    description:
      'You do not have permission to view this resource. If you believe this route should be accessible, return home and navigate from there.',
    metaTitle: '403: Access Restricted | Dosezy',
    metaDescription: 'Access to the requested Dosezy resource is restricted.',
  },
  '404': {
    code: '404',
    label: 'Route Missing',
    heading: 'Page Not Found',
    description:
      'The requested page, documentation route, or download link does not exist, has expired, or may have been relocated.',
    metaTitle: '404: Page Not Found | Dosezy',
    metaDescription: 'The requested page could not be found on Dosezy.',
  },
  '429': {
    code: '429',
    label: 'Rate Limited',
    heading: 'Too Many Requests',
    description:
      'You have sent too many requests in a short period of time. Pause briefly before retrying or browse the offline patient docs.',
    metaTitle: '429: Too Many Requests | Dosezy',
    metaDescription: 'Rate limit exceeded while requesting a Dosezy page or service.',
    showRetry: true,
  },
  '500': {
    code: '500',
    label: 'Server Fault',
    heading: 'Internal Server Error',
    description:
      'An unexpected error occurred while processing this request. Try refreshing the page or return to the Dosezy homepage.',
    metaTitle: '500: Internal Server Error | Dosezy',
    metaDescription: 'An unexpected server error occurred on Dosezy.',
    showRetry: true,
    showStatusLink: true,
  },
  '503': {
    code: '503',
    label: 'Scheduled Maintenance',
    heading: 'Service Unavailable',
    description:
      'This endpoint is temporarily offline for maintenance or capacity scaling. The offline Android client continues working uninterrupted on your device.',
    metaTitle: '503: Service Unavailable | Dosezy',
    metaDescription: 'Dosezy web service is temporarily unavailable for maintenance.',
    showRetry: true,
    showStatusLink: true,
  },
};

export const errorPagePaths: Set<string> = new Set(
  Object.keys(ERROR_PAGES).map((code) => `/${code}`)
);
