import importlib.util
import io
import json
from pathlib import Path
import re
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError, URLError

spec = importlib.util.spec_from_file_location('configure_gemini', Path(__file__).with_name('configure-gemini.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


def response(data):
    return io.BytesIO(json.dumps(data).encode())


class ConfigureGeminiTest(unittest.TestCase):
    def test_timeout_during_response_read_falls_back_to_another_model(self):
        class SlowResponse(io.BytesIO):
            def read(self, *args):raise TimeoutError('read timed out')
        calls=[]
        def opener(request, **kwargs):
            calls.append(request.full_url)
            if request.get_method() == 'GET':
                return response({'models': [
                    {'name':'models/gemini-flash-lite-latest','supportedGenerationMethods':['generateContent']},
                    {'name':'models/gemini-flash-latest','supportedGenerationMethods':['generateContent']}]})
            self.assertEqual(55,kwargs['timeout'])
            if 'gemini-flash-lite-latest:' in request.full_url:return SlowResponse()
            return response({'candidates':[{'content':{'parts':[{'text':'OK'}]}}]})
        self.assertEqual('gemini-flash-latest', module.validate_provider('example-key',opener))
        self.assertEqual(3,len(calls))

    def test_all_timeouts_produce_controlled_error_after_bounded_attempts(self):
        calls=[]
        def opener(request, **kwargs):
            calls.append(request.full_url)
            if request.get_method() == 'GET':
                return response({'models':[{'name':'models/gemini-flash-'+str(i),'supportedGenerationMethods':['generateContent']} for i in range(5)]})
            raise URLError(TimeoutError('timed out'))
        with self.assertRaisesRegex(ValueError,'Ninguno de los modelos'):
            module.validate_provider('example-key',opener)
        self.assertEqual(4,len(calls))

    def test_listing_timeout_has_a_clear_message(self):
        def opener(request, **kwargs):raise TimeoutError('timed out')
        with self.assertRaisesRegex(RuntimeError,'lista de modelos.*tiempo de espera'):
            module.validate_provider('example-key',opener)

    def test_retries_only_missing_models_and_accepts_dotted_key(self):
        calls = []
        def opener(request, **kwargs):
            calls.append(request.full_url)
            if request.get_method() == 'GET':
                return response({'models': [
                    {'name': 'models/gemini-flash-latest', 'supportedGenerationMethods': ['generateContent']},
                    {'name': 'models/gemini-2.5-flash', 'supportedGenerationMethods': ['generateContent']}]})
            if 'gemini-flash-latest:' in request.full_url:
                raise HTTPError(request.full_url, 404, 'Missing model', {}, None)
            return response({'candidates': [{'content': {'parts': [{'text': 'OK'}]}}]})
        self.assertEqual('gemini-2.5-flash', module.validate_provider('example.key_for_test_1234567890', opener))
        self.assertEqual(3, len(calls))

    def test_listing_error_identifies_the_failing_step(self):
        def opener(request, **kwargs):
            raise HTTPError(request.full_url, 403, 'Forbidden', {}, None)
        with self.assertRaisesRegex(RuntimeError, 'listar los modelos.*403'):
            module.validate_provider('example-key', opener)

    def test_quota_error_is_not_retried_against_more_models(self):
        calls = []
        def opener(request, **kwargs):
            calls.append(request.full_url)
            if request.get_method() == 'GET':
                return response({'models': [{'name': 'models/gemini-flash-latest', 'supportedGenerationMethods': ['generateContent']}]})
            raise HTTPError(request.full_url, 429, 'Quota', {}, None)
        with self.assertRaisesRegex(RuntimeError, 'generación.*429'):
            module.validate_provider('example-key', opener)
        self.assertEqual(2, len(calls))

    def test_thought_only_response_is_not_treated_as_working_generation(self):
        def opener(request, **kwargs):
            if request.get_method() == 'GET':
                return response({'models': [{'name': 'models/gemini-flash-latest', 'supportedGenerationMethods': ['generateContent']}]})
            return response({'candidates': [{'content': {'parts': [{'thought': True, 'text': 'thinking'}]}}]})
        with self.assertRaisesRegex(ValueError, 'texto visible'):
            module.validate_provider('example-key', opener)

    def test_configure_preserves_other_settings_and_existing_backup(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory)/'syncpass.env'
            path.write_text('DATABASE_USER=demo\nGEMINI_API_KEY=old\nGEMINI_MODEL=old-model\n')
            original = path.read_text()
            key = 'example.key_for_test_1234567890'
            with patch.object(module.os, 'geteuid', return_value=0, create=True), patch.object(module.getpass, 'getpass', return_value=key), patch.object(module, 'validate_provider', return_value='gemini-flash-latest'):
                module.configure(path)
            content = path.read_text()
            self.assertIn('DATABASE_USER=demo\n', content)
            self.assertIn('GEMINI_API_KEY='+key, content)
            self.assertIn('GEMINI_MODEL=gemini-flash-latest', content)
            self.assertEqual(original, next(Path(directory).glob('syncpass.env.backup-*')).read_text())

    def test_failed_validation_never_changes_existing_config(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory)/'syncpass.env';path.write_text('DATABASE_USER=demo\n')
            with patch.object(module.os, 'geteuid', return_value=0, create=True), patch.object(module.getpass, 'getpass', return_value='example.key_for_test_1234567890'), patch.object(module, 'validate_provider', side_effect=RuntimeError('HTTP 404')):
                with self.assertRaises(RuntimeError):module.configure(path)
            self.assertEqual('DATABASE_USER=demo\n', path.read_text())
            self.assertEqual([], list(Path(directory).glob('syncpass.env.backup-*')))


if __name__ == '__main__':
    unittest.main()
